package com.example.demo.statistics;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class SeatStatisticsRepository {
    private final JdbcTemplate jdbc;

    SeatStatisticsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    record SeatInterval(long seatId, LocalDateTime start, LocalDateTime end, boolean checkedIn) {}

    List<SeatInterval> findActiveSeatsWithReservations(LocalDateTime from, LocalDateTime until) {
        // One snapshot for the current active-seat denominator and matching reservations.
        return jdbc.query("""
                SELECT s.seat_id, r.start_time, r.end_time, r.status
                FROM seats s
                LEFT JOIN reservations r ON r.seat_id = s.seat_id
                  AND r.status IN ('RESERVED', 'CHECKED_IN')
                  AND r.start_time < ? AND r.end_time > ?
                WHERE s.is_active = 'Y'
                ORDER BY s.seat_id, r.start_time
                """, (rs, row) -> {
            Timestamp start = rs.getTimestamp("start_time");
            Timestamp end = rs.getTimestamp("end_time");
            return new SeatInterval(rs.getLong("seat_id"), start == null ? null : start.toLocalDateTime(),
                    end == null ? null : end.toLocalDateTime(), "CHECKED_IN".equals(rs.getString("status")));
        }, Timestamp.valueOf(until), Timestamp.valueOf(from));
    }
}
