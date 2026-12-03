package com.example.demo.reservation;

import com.example.demo.common.CurrentUser;
import com.example.demo.common.TimeConfig;
import com.example.demo.policy.PolicyService;
import com.example.demo.seat.SeatStatusChangedEvent;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/reservations")
public class ReservationCheckInController {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Duration TOKEN_LIFETIME = Duration.ofMinutes(3);

    private final JdbcTemplate jdbc;
    private final PolicyService policies;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public ReservationCheckInController(JdbcTemplate jdbc, PolicyService policies, Clock clock,
                                        ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.policies = policies;
        this.clock = clock;
        this.events = events;
    }

    public record CheckInToken(String token, String expires_at) {}

    public record CheckInRequest(String token) {}

    private record Reservation(long seatId, int floor, LocalDateTime startsAt, LocalDateTime endsAt,
                               String status, String tokenHash, LocalDateTime tokenExpiresAt) {}

    @PostMapping("/{id}/check-in-token")
    @Transactional
    public ResponseEntity<CheckInToken> issueToken(Authentication authentication, @AuthenticationPrincipal Jwt user,
                                                  @PathVariable("id") long id) {
        long userId = requireStudent(authentication, user);
        Reservation reservation = findOwnedReservation(id, userId);
        LocalDateTime now = LocalDateTime.now(clock);
        Duration window = policies.checkInWindow();
        LocalDateTime deadline = earlier(reservation.endsAt(), reservation.startsAt().plus(window));
        if (!"RESERVED".equals(reservation.status()) || now.isBefore(reservation.startsAt())
                || !now.isBefore(deadline)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "체크인 가능 시간에만 QR을 발급할 수 있습니다.");
        }

        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        LocalDateTime expiresAt = earlier(deadline, now.plus(TOKEN_LIFETIME));
        Timestamp at = Timestamp.valueOf(now);
        int updated = jdbc.update("""
                UPDATE reservations
                SET check_in_token_hash = ?, check_in_token_expires_at = ?
                WHERE reservation_id = ? AND user_id = ? AND status = 'RESERVED'
                  AND start_time <= ? AND end_time > ? AND start_time > ?
                """, hash(token), Timestamp.valueOf(expiresAt), id, userId,
                at, at, Timestamp.valueOf(now.minus(window)));
        if (updated != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "예약 상태가 바뀌었습니다. 다시 확인해 주세요.");
        }

        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new CheckInToken(token, expiresAt.atZone(TimeConfig.ZONE).toOffsetDateTime().toString()));
    }

    @PostMapping("/{id}/check-in")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void checkIn(Authentication authentication, @AuthenticationPrincipal Jwt user,
                        @PathVariable("id") long id, @RequestBody CheckInRequest request) {
        long userId = requireStudent(authentication, user);
        if (request.token() == null || !request.token().matches("[A-Za-z0-9_-]{43}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "새 체크인 QR을 발급해 주세요.");
        }

        String tokenHash = hash(request.token());
        LocalDateTime now = LocalDateTime.now(clock);
        Timestamp at = Timestamp.valueOf(now);
        Timestamp earliestStart = Timestamp.valueOf(now.minus(policies.checkInWindow()));
        int updated = jdbc.update("""
                UPDATE reservations SET status = 'CHECKED_IN'
                WHERE reservation_id = ? AND user_id = ? AND status = 'RESERVED'
                  AND start_time <= ? AND end_time > ? AND start_time > ?
                  AND check_in_token_hash = ? AND check_in_token_expires_at > ?
                """, id, userId, at, at, earliestStart, tokenHash, at);

        Reservation reservation = findOwnedReservation(id, userId);
        if (updated == 1) {
            events.publishEvent(new SeatStatusChangedEvent(reservation.seatId(), reservation.floor(),
                    reservation.startsAt().toLocalDate()));
            return;
        }
        // 응답을 놓친 경우 같은 QR의 재시도에는 이미 처리된 성공 결과를 돌려준다.
        if ("CHECKED_IN".equals(reservation.status())
                && tokenHash.equals(reservation.tokenHash())
                && reservation.tokenExpiresAt() != null && now.isBefore(reservation.tokenExpiresAt())) {
            return;
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "QR이 만료됐거나 사용할 수 없습니다. 예약 상태를 확인해 주세요.");
    }

    private Reservation findOwnedReservation(long id, long userId) {
        return jdbc.query("""
                SELECT r.seat_id, s.floor, r.start_time, r.end_time, r.status,
                       r.check_in_token_hash, r.check_in_token_expires_at
                FROM reservations r JOIN seats s ON s.seat_id = r.seat_id
                WHERE r.reservation_id = ? AND r.user_id = ?
                """, (rs, row) -> {
            Timestamp expiresAt = rs.getTimestamp("check_in_token_expires_at");
            return new Reservation(rs.getLong("seat_id"), rs.getInt("floor"),
                    rs.getTimestamp("start_time").toLocalDateTime(), rs.getTimestamp("end_time").toLocalDateTime(),
                    rs.getString("status"), rs.getString("check_in_token_hash"),
                    expiresAt == null ? null : expiresAt.toLocalDateTime());
        }, id, userId).stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "본인 예약을 찾을 수 없습니다."));
    }

    private static long requireStudent(Authentication authentication, Jwt user) {
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인 후 체크인해 주세요.");
        }
        if (authentication == null || authentication.getAuthorities().stream()
                .noneMatch(authority -> "ROLE_STUDENT".equals(authority.getAuthority()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "학생 계정만 체크인할 수 있습니다.");
        }
        return CurrentUser.id(user);
    }

    private static LocalDateTime earlier(LocalDateTime first, LocalDateTime second) {
        return first.isBefore(second) ? first : second;
    }

    private static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 해시를 생성할 수 없습니다.", error);
        }
    }
}
