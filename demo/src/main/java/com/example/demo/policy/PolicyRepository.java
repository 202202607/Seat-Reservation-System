package com.example.demo.policy;

import java.sql.Date;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PolicyRepository {
    private final JdbcTemplate jdbc;

    PolicyRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    record Limits(int maxAdvanceDays, int maxReservationHours) {}
    record StoredPolicies(Limits normal, ExamPeriodPolicy exam) {}

    StoredPolicies findPolicies() {
        return jdbc.query("""
                SELECT policy_code, enabled, start_date, end_date, max_advance_days, max_reservation_hours
                FROM reservation_policies WHERE policy_code IN ('NORMAL', 'EXAM')
                """, rs -> {
            Map<String, ExamPeriodPolicy> rows = new HashMap<>();
            while (rs.next()) {
                rows.put(rs.getString("policy_code"), new ExamPeriodPolicy(rs.getInt("enabled") == 1,
                        toLocalDate(rs.getDate("start_date")), toLocalDate(rs.getDate("end_date")),
                        rs.getInt("max_advance_days"), rs.getInt("max_reservation_hours")));
            }
            ExamPeriodPolicy normal = rows.get("NORMAL");
            ExamPeriodPolicy exam = rows.get("EXAM");
            if (normal == null || exam == null) {
                throw new IllegalStateException("예약 정책 초기 행이 없습니다. V3 적용 상태를 확인해 주세요.");
            }
            return new StoredPolicies(new Limits(normal.maxAdvanceDays(), normal.maxReservationHours()), exam);
        });
    }

    void saveExam(ExamPeriodPolicy policy) {
        int updated = jdbc.update("""
                UPDATE reservation_policies
                SET enabled = ?, start_date = ?, end_date = ?, max_advance_days = ?, max_reservation_hours = ?
                WHERE policy_code = 'EXAM'
                """, statement -> {
            statement.setInt(1, policy.enabled() ? 1 : 0);
            statement.setDate(2, toSqlDate(policy.startDate()));
            statement.setDate(3, toSqlDate(policy.endDate()));
            statement.setInt(4, policy.maxAdvanceDays());
            statement.setInt(5, policy.maxReservationHours());
        });
        if (updated != 1) throw new IllegalStateException("시험 기간 정책 초기 행이 없습니다.");
    }

    private static LocalDate toLocalDate(Date date) {
        return date == null ? null : date.toLocalDate();
    }

    private static Date toSqlDate(LocalDate date) {
        return date == null ? null : Date.valueOf(date);
    }
}
