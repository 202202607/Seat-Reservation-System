package com.example.demo;

import com.example.demo.common.TimeConfig;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/students")
public class AdminStudentController {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public AdminStudentController(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public record StudentView(long student_id, String studentid, String name, Integer floor,
                              Integer seat_number, String restricted_until,
                              boolean restricted, int noshow_count) {}

    public record RestrictionRequest(String restricted_until) {}

    @GetMapping
    public List<StudentView> students(Authentication authentication) {
        requireAdmin(authentication);
        LocalDateTime now = LocalDateTime.now(clock);
        Timestamp at = Timestamp.valueOf(now);
        return jdbc.query("""
                SELECT m.id, m.studentid, m.name, m.restricted_until, COALESCE(m.noshow_count, 0) AS noshow_count,
                       current_seat.floor, current_seat.seat_number
                FROM APP_MEMBERS m
                LEFT JOIN (
                    SELECT r.user_id, s.floor, s.seat_number,
                           ROW_NUMBER() OVER (
                               PARTITION BY r.user_id ORDER BY r.start_time DESC, r.reservation_id DESC
                           ) AS seat_rank
                    FROM reservations r
                    JOIN seats s ON s.seat_id = r.seat_id AND s.is_active = 'Y'
                    WHERE r.status = 'CHECKED_IN' AND r.start_time <= ? AND r.end_time > ?
                ) current_seat ON current_seat.user_id = m.id AND current_seat.seat_rank = 1
                WHERE m.role = 'ROLE_STUDENT'
                ORDER BY m.studentid, m.id
                """, (rs, row) -> {
            Timestamp stored = rs.getTimestamp("restricted_until");
            LocalDateTime until = stored == null ? null : stored.toLocalDateTime();
            String untilIso = until == null ? null : until.atZone(TimeConfig.ZONE).toOffsetDateTime().toString();
            return new StudentView(rs.getLong("id"), rs.getString("studentid"), rs.getString("name"),
                    rs.getObject("floor", Integer.class), rs.getObject("seat_number", Integer.class),
                    untilIso, until != null && until.isAfter(now), rs.getInt("noshow_count"));
        }, at, at);
    }

    @PutMapping("/{id}/restriction")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void restrict(Authentication authentication, @PathVariable("id") long id,
                         @RequestBody RestrictionRequest request) {
        requireAdmin(authentication);
        if (request.restricted_until() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "제한 종료 시각을 입력해 주세요.");
        }

        LocalDateTime until;
        try {
            until = OffsetDateTime.parse(request.restricted_until())
                    .atZoneSameInstant(TimeConfig.ZONE).toLocalDateTime();
        } catch (DateTimeParseException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "제한 종료 시각의 형식이 올바르지 않습니다.");
        }
        if (!until.isAfter(LocalDateTime.now(clock))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "제한 종료 시각은 현재보다 늦어야 합니다.");
        }

        updateRestriction(id, Timestamp.valueOf(until));
    }

    @DeleteMapping("/{id}/restriction")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void release(Authentication authentication, @PathVariable("id") long id) {
        requireAdmin(authentication);
        updateRestriction(id, null);
    }

    private void requireAdmin(Authentication authentication) {
        if (authentication == null || authentication.getAuthorities().stream()
                .noneMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "관리자만 학생 정보를 관리할 수 있습니다.");
        }
    }

    private void updateRestriction(long id, Timestamp until) {
        int updated = jdbc.update("""
                UPDATE APP_MEMBERS SET restricted_until = ?
                WHERE id = ? AND role = 'ROLE_STUDENT'
                """, statement -> {
            statement.setTimestamp(1, until);
            statement.setLong(2, id);
        });
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "학생 계정을 찾을 수 없습니다.");
        }
    }
}
