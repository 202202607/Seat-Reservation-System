package com.example.demo;

import com.example.demo.common.TimeConfig;
import com.example.demo.reservation.ReservationRepository;
import com.example.demo.seat.SeatStatusChangedEvent;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin")
public class AdminReservationController {
    private final JdbcTemplate jdbc;
    private final ReservationRepository reservations;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public AdminReservationController(JdbcTemplate jdbc, ReservationRepository reservations,
                                      ApplicationEventPublisher events, Clock clock) {
        this.jdbc = jdbc;
        this.reservations = reservations;
        this.events = events;
        this.clock = clock;
    }

    public enum CancellationReason {
        FACILITY_EMERGENCY_CHECK, RULE_VIOLATION, SYSTEM_ERROR_CORRECTION, OTHER
    }

    public record ReservationView(long reservation_id, String name, String studentid,
                                  String start_at, String end_at) {}

    public record ForceCancelRequest(CancellationReason reason, boolean apply_no_show_penalty) {}

    private record CancellationTarget(long userId, long seatId, int floor, LocalDate date) {}

    @GetMapping("/seats/{seatId}/current-reservation")
    public ReservationView currentReservation(Authentication authentication, @PathVariable("seatId") long seatId) {
        requireAdmin(authentication);
        Timestamp now = Timestamp.valueOf(LocalDateTime.now(clock));
        return jdbc.query("""
                SELECT r.reservation_id, r.start_time, r.end_time, m.name, m.studentid
                FROM reservations r
                JOIN APP_MEMBERS m ON m.id = r.user_id
                JOIN seats s ON s.seat_id = r.seat_id AND s.is_active = 'Y'
                WHERE r.seat_id = ?
                  AND r.status IN ('RESERVED', 'CHECKED_IN')
                  AND r.start_time <= ? AND r.end_time > ?
                ORDER BY CASE WHEN r.status = 'CHECKED_IN' THEN 0 ELSE 1 END,
                         r.start_time DESC, r.reservation_id DESC
                FETCH FIRST 1 ROW ONLY
                """, (rs, row) -> new ReservationView(rs.getLong("reservation_id"),
                rs.getString("name"), rs.getString("studentid"),
                asKoreanTime(rs.getTimestamp("start_time")), asKoreanTime(rs.getTimestamp("end_time"))),
                seatId, now, now).stream().findFirst().orElseThrow(() ->
                    new ResponseStatusException(HttpStatus.NOT_FOUND, "현재 이 좌석을 사용하거나 체크인 대기 중인 예약이 없습니다."));
    }

    @PostMapping("/reservations/{reservationId}/force-cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void forceCancel(Authentication authentication, @PathVariable("reservationId") long reservationId,
                            @RequestBody ForceCancelRequest request) {
        requireAdmin(authentication);
        if (request.reason() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "취소 사유를 선택해 주세요.");
        }

        CancellationTarget target = jdbc.query("""
                SELECT r.user_id, r.seat_id, r.start_time, s.floor
                FROM reservations r JOIN seats s ON s.seat_id = r.seat_id
                WHERE r.reservation_id = ?
                """, (rs, row) -> new CancellationTarget(rs.getLong("user_id"), rs.getLong("seat_id"),
                rs.getInt("floor"), rs.getTimestamp("start_time").toLocalDateTime().toLocalDate()),
                reservationId).stream().findFirst().orElseThrow(() ->
                    new ResponseStatusException(HttpStatus.NOT_FOUND, "예약을 찾을 수 없습니다."));

        if (request.apply_no_show_penalty() && !reservations.lockMember(target.userId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "예약자의 회원 정보를 찾을 수 없습니다.");
        }

        Timestamp now = Timestamp.valueOf(LocalDateTime.now(clock));
        int cancelled = jdbc.update("""
                UPDATE reservations
                SET status = 'CANCELLED', cancelled_at = ?, cancelled_by = 'ADMIN', cancel_reason = ?
                WHERE reservation_id = ? AND status IN ('RESERVED', 'CHECKED_IN')
                  AND start_time <= ? AND end_time > ?
                """, now, request.reason().name(), reservationId, now, now);
        if (cancelled != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 취소됐거나 이용 시간이 끝난 예약입니다.");
        }

        if (request.apply_no_show_penalty()) {
            int updated = jdbc.update("""
                    UPDATE APP_MEMBERS SET noshow_count = COALESCE(noshow_count, 0) + 1
                    WHERE id = ?
                    """, target.userId());
            if (updated != 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "노쇼 횟수를 갱신하지 못했습니다.");
            }
        }

        events.publishEvent(new SeatStatusChangedEvent(target.seatId(), target.floor(), target.date()));
    }

    private static String asKoreanTime(Timestamp timestamp) {
        return timestamp.toLocalDateTime().atZone(TimeConfig.ZONE).toOffsetDateTime().toString();
    }

    private static void requireAdmin(Authentication authentication) {
        if (authentication == null || authentication.getAuthorities().stream()
                .noneMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "관리자만 예약을 관리할 수 있습니다.");
        }
    }
}
