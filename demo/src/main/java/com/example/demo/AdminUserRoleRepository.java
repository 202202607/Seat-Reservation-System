package com.example.demo;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
class AdminUserRoleRepository {
    private static final RowMapper<User> USER = (rs, row) ->
            new User(rs.getLong("id"), rs.getString("studentid"), rs.getString("name"),
                    rs.getString("role"), rs.getString("status"), rs.getInt("login_locked") != 0);

    private final JdbcTemplate jdbc;

    AdminUserRoleRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    record User(long id, String studentid, String name, String role, String status, boolean login_locked) {
        boolean available() {
            return Member.STATUS_ACTIVE.equals(status) && !login_locked;
        }
    }

    List<User> list() {
        return jdbc.query("""
                SELECT id, studentid, name, role, status, login_locked
                FROM APP_MEMBERS WHERE role IN ('ROLE_STUDENT', 'ROLE_ADMIN')
                ORDER BY studentid, id
                """, USER);
    }

    void lockRoleChanges() {
        jdbc.queryForObject("SELECT id FROM ADMIN_ROLE_CHANGE_GUARD WHERE id = 1 FOR UPDATE", Long.class);
    }

    Optional<User> findForChange(long id) {
        return jdbc.query("""
                SELECT id, studentid, name, role, status, login_locked
                FROM APP_MEMBERS WHERE id = ? FOR UPDATE
                """, USER, id).stream().findFirst();
    }

    int countAvailableAdmins() {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM APP_MEMBERS
                WHERE role = 'ROLE_ADMIN' AND status = 'ACTIVE' AND login_locked = 0
                """, Integer.class);
    }

    void updateRole(long id, String role) {
        jdbc.update("UPDATE APP_MEMBERS SET role = ? WHERE id = ?", role, id);
        jdbc.update("UPDATE AUTH_SESSIONS SET REVOKED = 1 WHERE MEMBER_ID = ? AND REVOKED = 0", id);
    }
}
