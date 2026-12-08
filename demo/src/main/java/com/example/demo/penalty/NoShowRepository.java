package com.example.demo.penalty;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class NoShowRepository {
    private final JdbcTemplate jdbc;
    public NoShowRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public record Candidate(long id, long userId, long seatId, int floor, LocalDateTime start) {}
    public List<Candidate> overdue(LocalDateTime cutoff, int limit) {
        return overdueAfter(cutoff, limit, 0);
    }
    public List<Candidate> overdueAfter(LocalDateTime cutoff, int limit, long afterId) {
        return jdbc.query("""
                SELECT r.reservation_id, r.user_id, r.seat_id, s.floor, r.start_time
                FROM reservations r JOIN seats s ON s.seat_id = r.seat_id
                WHERE r.status = 'RESERVED' AND r.start_time <= ? AND r.reservation_id > ?
                ORDER BY r.reservation_id FETCH FIRST ? ROWS ONLY
                """, (rs, row) -> new Candidate(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getInt(4),
                rs.getTimestamp(5).toLocalDateTime()), Timestamp.valueOf(cutoff), afterId, limit);
    }
    public boolean lockStudent(long userId) {
        return !jdbc.queryForList("SELECT id FROM APP_MEMBERS WHERE id = ? AND role = 'ROLE_STUDENT' FOR UPDATE",
                Long.class, userId).isEmpty();
    }
    public int cancelIfOverdue(long id, LocalDateTime now, LocalDateTime cutoff) {
        return jdbc.update("""
                UPDATE reservations SET status = 'AUTO_CANCELLED', cancelled_at = ?, cancelled_by = 'SYSTEM',
                    cancel_reason = 'NO_SHOW', check_in_token_hash = NULL, check_in_token_expires_at = NULL
                WHERE reservation_id = ? AND status = 'RESERVED' AND start_time <= ?
                """, Timestamp.valueOf(now), id, Timestamp.valueOf(cutoff));
    }
    public void increment(long userId, int threshold, LocalDateTime until) {
        jdbc.update("""
                UPDATE APP_MEMBERS SET noshow_count = COALESCE(noshow_count, 0) + 1,
                    restricted_until = CASE
                        WHEN COALESCE(noshow_count, 0) + 1 >= ?
                         AND (restricted_until IS NULL OR restricted_until < ?) THEN ?
                        ELSE restricted_until END
                WHERE id = ? AND role = 'ROLE_STUDENT'
                """, threshold, Timestamp.valueOf(until), Timestamp.valueOf(until), userId);
    }
    public void reset(long userId) {
        jdbc.update("UPDATE APP_MEMBERS SET noshow_count = 0 WHERE id = ? AND role = 'ROLE_STUDENT'", userId);
    }
}
