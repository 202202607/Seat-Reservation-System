package com.example.demo.reservation;

import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

/**
 * reservations 테이블 접근.
 * 두 구간 [s1, e1), [s2, e2) 는 s1 < e2 AND e1 > s2 일 때 겹친다.
 */
@Repository
public class ReservationRepository {
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");
    private final JdbcTemplate jdbc;

    public ReservationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record CancellationTarget(long seatId, Integer floor, LocalDateTime start) {}

    public boolean isActiveStudent(long userId) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM APP_MEMBERS
                WHERE id = ? AND status = 'ACTIVE' AND role = 'ROLE_STUDENT'
                """, Integer.class, userId);
        return count != null && count == 1;
    }

    /**
     * All stored states, including past and cancelled bookings; newest use time first.
     * RESERVED 예약은 시작 후 checkInWindow(체크인 대기)까지 취소할 수 있다 (US-09 AC1).
     */
    public List<ReservationHistoryItem> findHistory(long userId, LocalDateTime now, Duration checkInWindow) {
        return jdbc.query("""
                SELECT r.reservation_id, r.seat_id, r.start_time, r.end_time, r.status,
                       r.cancelled_at, s.floor, s.seat_number, s.room_name
                FROM reservations r LEFT JOIN seats s ON s.seat_id = r.seat_id
                WHERE r.user_id = ?
                ORDER BY r.start_time DESC, r.reservation_id DESC
                """, (rs, row) -> {
            LocalDateTime start = rs.getTimestamp("start_time").toLocalDateTime();
            LocalDateTime end = rs.getTimestamp("end_time").toLocalDateTime();
            String status = rs.getString("status");
            Timestamp cancelled = rs.getTimestamp("cancelled_at");
            LocalDateTime cancelUntil = start.plus(checkInWindow);
            boolean reserved = "RESERVED".equals(status);
            return new ReservationHistoryItem(rs.getLong("reservation_id"), rs.getLong("seat_id"),
                    rs.getObject("floor", Integer.class), rs.getObject("seat_number", Integer.class),
                    rs.getString("room_name"), start.toLocalDate().toString(),
                    start.format(HH_MM), end.format(HH_MM),
                    start.atZone(com.example.demo.common.TimeConfig.ZONE).toOffsetDateTime().toString(),
                    end.atZone(com.example.demo.common.TimeConfig.ZONE).toOffsetDateTime().toString(),
                    status, reserved && cancelUntil.isAfter(now),
                    cancelled == null ? null : cancelled.toLocalDateTime()
                            .atZone(com.example.demo.common.TimeConfig.ZONE).toOffsetDateTime().toString(),
                    reserved ? cancelUntil.atZone(com.example.demo.common.TimeConfig.ZONE).toOffsetDateTime().toString() : null);
        }, userId);
    }

    public Optional<CancellationTarget> findCancellationTarget(long id, long userId) {
        return jdbc.query("""
                SELECT r.seat_id, s.floor, r.start_time FROM reservations r
                LEFT JOIN seats s ON s.seat_id = r.seat_id
                WHERE r.reservation_id = ? AND r.user_id = ?
                """, (rs, row) -> new CancellationTarget(rs.getLong("seat_id"),
                rs.getObject("floor", Integer.class), rs.getTimestamp("start_time").toLocalDateTime()),
                id, userId).stream().findFirst();
    }

    /**
     * The database checks owner, state and the cancel deadline in one update.
     * startedAfter = 지금 - 체크인 제한 시간. 시작 시각이 이보다 뒤면(= 아직 체크인 대기 이전/중이면) 취소한다.
     */
    public int cancelIfAllowed(long id, long userId, LocalDateTime now, LocalDateTime startedAfter,
                               StudentCancellationReason reason) {
        return jdbc.update("""
                UPDATE reservations SET status = 'CANCELLED', cancelled_at = ?, cancelled_by = 'STUDENT', cancel_reason = ?
                WHERE reservation_id = ? AND user_id = ? AND status = 'RESERVED' AND start_time > ?
                """, Timestamp.valueOf(now), reason.name(), id, userId, Timestamp.valueOf(startedAfter));
    }

    /** 해당 층에서 시간대가 겹치는 RESERVED/CHECKED_IN 예약 목록 (US-04). */
    public List<SeatOccupancy> findOccupyingOnFloor(int floor, TimeSlot slot) {
        return jdbc.query("""
                SELECT r.seat_id, r.user_id, r.status
                FROM reservations r
                JOIN seats s ON s.seat_id = r.seat_id
                WHERE s.floor = ?
                  AND r.status IN (?, ?)
                  AND r.start_time < ? AND r.end_time > ?
                """,
                (rs, row) -> new SeatOccupancy(rs.getLong("seat_id"), rs.getLong("user_id"),
                        ReservationStatus.valueOf(rs.getString("status"))),
                floor, occupying(0), occupying(1), Timestamp.valueOf(slot.end()), Timestamp.valueOf(slot.start()));
    }

    /** 같은 학생이 겹치는 시간대에 이미 예약을 가지고 있는지 (US-05 AC2). */
    public boolean existsUserOverlap(long userId, TimeSlot slot) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM reservations
                WHERE user_id = ? AND status IN (?, ?)
                  AND start_time < ? AND end_time > ?
                """, Integer.class,
                userId, occupying(0), occupying(1), Timestamp.valueOf(slot.end()), Timestamp.valueOf(slot.start()));
        return count != null && count > 0;
    }

    /** 같은 좌석이 겹치는 시간대에 이미 예약되어 있는지 (US-05 AC3). */
    public boolean existsSeatOverlap(long seatId, TimeSlot slot) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM reservations
                WHERE seat_id = ? AND status IN (?, ?)
                  AND start_time < ? AND end_time > ?
                """, Integer.class,
                seatId, occupying(0), occupying(1), Timestamp.valueOf(slot.end()), Timestamp.valueOf(slot.start()));
        return count != null && count > 0;
    }

    /**
     * 회원 행을 비관적 잠금한다. 같은 학생이 서로 다른 좌석을 동시에 요청해도
     * 본인 중복 예약 검사가 경쟁 상태에 빠지지 않도록 직렬화한다.
     *
     * @return 회원이 존재하면 true
     */
    public boolean lockMember(long userId) {
        List<Long> ids = jdbc.queryForList("SELECT id FROM APP_MEMBERS WHERE id = ? FOR UPDATE", Long.class, userId);
        return !ids.isEmpty();
    }

    /** 회원 행 잠금 이후 현재 새 예약 제한이 적용 중인지 확인한다. */
    public boolean isReservationRestricted(long userId, LocalDateTime now) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM APP_MEMBERS
                WHERE id = ? AND restricted_until > ?
                """, Integer.class, userId, Timestamp.valueOf(now));
        return count != null && count > 0;
    }

    public Optional<LocalDateTime> restrictionEnd(long userId) {
        return jdbc.query("SELECT restricted_until FROM APP_MEMBERS WHERE id = ? AND restricted_until IS NOT NULL",
                (rs, row) -> rs.getTimestamp(1).toLocalDateTime(), userId).stream().findFirst();
    }

    /** RESERVED 상태로 예약을 저장하고 생성된 reservation_id 를 돌려준다. */
    public long insertReserved(long userId, long seatId, TimeSlot slot) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("""
                    INSERT INTO reservations (seat_id, user_id, start_time, end_time, status)
                    VALUES (?, ?, ?, ?, ?)
                    """, new String[] {"reservation_id"});
            ps.setLong(1, seatId);
            ps.setLong(2, userId);
            ps.setTimestamp(3, Timestamp.valueOf(slot.start()));
            ps.setTimestamp(4, Timestamp.valueOf(slot.end()));
            ps.setString(5, ReservationStatus.RESERVED.name());
            return ps;
        }, keys);
        Number key = keys.getKey();
        return key == null ? -1L : key.longValue();
    }

    private static String occupying(int index) {
        return ReservationStatus.OCCUPYING.get(index).name();
    }
}
