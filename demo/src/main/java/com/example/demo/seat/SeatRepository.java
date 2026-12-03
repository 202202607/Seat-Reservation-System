package com.example.demo.seat;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** seats 테이블 접근. 모든 SQL 은 파라미터 바인딩(?)만 사용한다. */
@Repository
public class SeatRepository {
    private static final String COLUMNS = "seat_id, seat_number, floor, room_name, is_active";

    private final JdbcTemplate jdbc;

    public SeatRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record SeatSnapshot(Seat seat, SeatStatus status) {}

    /** 한 시점의 모든 활성 좌석과 점유 상태를 층·좌석 번호순으로 조회한다. */
    public List<SeatSnapshot> findCurrentStatus(LocalDateTime now) {
        Timestamp at = Timestamp.valueOf(now);
        return jdbc.query("""
                SELECT s.seat_id, s.seat_number, s.floor, s.room_name, s.is_active,
                       CASE
                           WHEN occupancy.priority = 2 THEN 'IN_USE'
                           WHEN occupancy.priority = 1 THEN 'RESERVED'
                           ELSE 'AVAILABLE'
                       END AS display_status
                FROM seats s
                LEFT JOIN (
                    SELECT r.seat_id,
                           MAX(CASE WHEN r.status = 'CHECKED_IN' THEN 2 ELSE 1 END) AS priority
                    FROM reservations r
                    WHERE r.status IN ('RESERVED', 'CHECKED_IN')
                      AND r.start_time <= ? AND r.end_time > ?
                    GROUP BY r.seat_id
                ) occupancy ON occupancy.seat_id = s.seat_id
                WHERE s.is_active = 'Y'
                ORDER BY s.floor, s.seat_number, s.seat_id
                """,
                (rs, row) -> new SeatSnapshot(map(rs, row),
                        SeatStatus.valueOf(rs.getString("display_status"))),
                at, at);
    }

    /** 해당 층의 사용 가능한 좌석을 번호순으로. */
    public List<Seat> findActiveByFloor(int floor) {
        return jdbc.query("SELECT " + COLUMNS + " FROM seats WHERE floor = ? AND is_active = 'Y' ORDER BY seat_number",
                SeatRepository::map, floor);
    }

    /** 좌석 행을 비관적 잠금(SELECT ... FOR UPDATE)하고 읽는다. 같은 좌석에 대한 동시 예약을 직렬화한다. */
    public Optional<Seat> findByIdForUpdate(long seatId) {
        List<Seat> rows = jdbc.query("SELECT " + COLUMNS + " FROM seats WHERE seat_id = ? FOR UPDATE",
                SeatRepository::map, seatId);
        return rows.stream().findFirst();
    }

    private static Seat map(ResultSet rs, int row) throws SQLException {
        return new Seat(rs.getLong("seat_id"), rs.getInt("seat_number"), rs.getInt("floor"),
                rs.getString("room_name"), "Y".equals(rs.getString("is_active")));
    }
}
