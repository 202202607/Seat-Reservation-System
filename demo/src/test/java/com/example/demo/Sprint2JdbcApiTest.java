package com.example.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.example.demo.common.TimeConfig;
import com.example.demo.policy.AdminExamPolicyController;
import com.example.demo.policy.PolicyRepository;
import com.example.demo.policy.PolicyService;
import com.example.demo.policy.ReservationPolicyProperties;
import com.example.demo.reservation.CancellationReasonController;
import com.example.demo.reservation.ReservationController;
import com.example.demo.reservation.ReservationRepository;
import com.example.demo.reservation.ReservationService;
import com.example.demo.seat.SeatRepository;
import com.example.demo.statistics.AdminSeatStatisticsController;
import com.example.demo.statistics.SeatStatisticsRepository;
import com.example.demo.statistics.SeatStatisticsService;
import jakarta.servlet.Filter;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/** Isolated JDBC and HTTP integration. Run with H2 on the test classpath and -Dseat.sprint2.jdbc=true. */
@EnabledIfSystemProperty(named = "seat.sprint2.jdbc", matches = "true")
@SpringJUnitWebConfig(Sprint2JdbcApiTest.Config.class)
class Sprint2JdbcApiTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 9, 10, 0);
    private static final String EXAM = """
            {"enabled":true,"start_date":"2026-12-10","end_date":"2026-12-12",
              "max_advance_days":1,"max_reservation_hours":3}
            """;
    private static final String ADMIN_ROLE = "ROLE_ADMIN";
    private static final String STUDENT_ROLE = "ROLE_STUDENT";
    private static final String ADMIN_PATH = "/api/admin/users";

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableTransactionManagement
    @Import({SecurityConfig.class, ApiExceptionHandler.class, AdminUserRoleRepository.class, AdminUserRoleService.class,
            AdminUserRoleController.class, PolicyRepository.class, PolicyService.class, AdminExamPolicyController.class,
            ReservationRepository.class, ReservationService.class, ReservationController.class, ReservationHistoryController.class,
            CancellationReasonController.class, SeatRepository.class, SeatStatisticsRepository.class,
            SeatStatisticsService.class, AdminSeatStatisticsController.class})
    static class Config {
        @Bean DriverManagerDataSource dataSource() {
            var dataSource = new DriverManagerDataSource();
            dataSource.setDriverClassName("org.h2.Driver");
            return dataSource;
        }

        @Bean JdbcTemplate jdbc(DriverManagerDataSource dataSource) {
            return new JdbcTemplate(dataSource);
        }

        @Bean DataSourceTransactionManager transactionManager(DriverManagerDataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }

        @Bean JwtService jwtService() {
            return new JwtService(Base64.getEncoder().encodeToString(new byte[32]));
        }

        @Bean AuthService auth(JdbcTemplate jdbc, JwtService jwt, BCryptPasswordEncoder encoder) {
            return new AuthService(mock(MemberRepository.class), jdbc, jwt, encoder, 6);
        }

        @Bean Clock clock() {
            return Clock.fixed(NOW.atZone(TimeConfig.ZONE).toInstant(), TimeConfig.ZONE);
        }

        @Bean ReservationPolicyProperties policyProperties() {
            return new ReservationPolicyProperties(7, 4, LocalTime.of(9, 0), LocalTime.of(22, 0), 30, 15);
        }
    }

    @Autowired DriverManagerDataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtService jwt;
    @Autowired WebApplicationContext context;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        dataSource.setUrl("jdbc:h2:mem:sprint2_" + UUID.randomUUID() + ";MODE=Oracle;DB_CLOSE_DELAY=-1");
        jdbc.execute("""
                CREATE TABLE APP_MEMBERS (id BIGINT PRIMARY KEY, studentid VARCHAR2(30), name VARCHAR2(30),
                  role VARCHAR2(20), status VARCHAR2(10), login_locked NUMBER(1), noshow_count NUMBER(10),
                  restricted_until TIMESTAMP)
                """);
        jdbc.execute("""
                CREATE TABLE AUTH_SESSIONS (session_id VARCHAR2(40) PRIMARY KEY, member_id BIGINT,
                  refresh_hash VARCHAR2(64), expires_at TIMESTAMP, revoked NUMBER(1))
                """);
        jdbc.execute("CREATE TABLE admin_role_change_guard (id NUMBER(1) PRIMARY KEY)");
        jdbc.update("INSERT INTO admin_role_change_guard VALUES (1)");
        jdbc.execute("""
                CREATE TABLE reservation_policies (policy_code VARCHAR2(8) PRIMARY KEY, enabled NUMBER(1),
                  start_date DATE, end_date DATE, max_advance_days NUMBER(3), max_reservation_hours NUMBER(2))
                """);
        jdbc.update("INSERT INTO reservation_policies VALUES ('NORMAL', 1, NULL, NULL, 7, 4), ('EXAM', 0, NULL, NULL, 1, 3)");
        jdbc.execute("""
                CREATE TABLE seats (seat_id BIGINT PRIMARY KEY, seat_number INT, floor INT,
                  room_name VARCHAR2(30), is_active CHAR(1))
                """);
        jdbc.execute("""
                CREATE TABLE reservations (reservation_id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
                  seat_id BIGINT, user_id BIGINT, start_time TIMESTAMP, end_time TIMESTAMP, status VARCHAR2(20),
                  cancelled_at TIMESTAMP, cancelled_by VARCHAR2(16), cancel_reason VARCHAR2(64))
                """);
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
    }

    @Test
    void roleChangesRevokeOldSessionsEvenAfterGrantingAdminAgain() throws Exception {
        member(1, ADMIN_ROLE, "ACTIVE", false);
        member(2, STUDENT_ROLE, "ACTIVE", false);
        member(3, STUDENT_ROLE, "PENDING", false);
        member(4, STUDENT_ROLE, "ACTIVE", true);
        String administrator = access(1, ADMIN_ROLE);
        String student = access(2, STUDENT_ROLE);

        mvc.perform(bearer(grant(2), student)).andExpect(status().isForbidden());
        mvc.perform(bearer(delete(revokePath(1)), student)).andExpect(status().isForbidden());
        mvc.perform(bearer(grant(99), administrator)).andExpect(status().isNotFound());
        mvc.perform(bearer(grant(3), administrator)).andExpect(status().isConflict());
        mvc.perform(bearer(grant(4), administrator)).andExpect(status().isConflict());
        mvc.perform(bearer(grant(2).content("{\"role\":\"ROLE_STUDENT\"}"), administrator)).andExpect(status().isBadRequest());
        mvc.perform(bearer(delete(revokePath(1)), administrator)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("마지막")));
        mvc.perform(bearer(grant(2), administrator)).andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(true))
                .andExpect(jsonPath("$.user.role").value(ADMIN_ROLE));
        mvc.perform(bearer(grant(2), administrator)).andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(false));
        mvc.perform(bearer(get("/api/reservations/my"), student)).andExpect(status().isUnauthorized());

        var oldAdmin = access(2, ADMIN_ROLE);
        mvc.perform(bearer(get(ADMIN_PATH), oldAdmin)).andExpect(status().isOk());
        mvc.perform(bearer(delete(revokePath(1)), administrator)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("자신")));
        mvc.perform(bearer(delete(revokePath(2)), administrator)).andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value(STUDENT_ROLE));
        mvc.perform(bearer(delete(revokePath(2)), administrator)).andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(false));
        mvc.perform(bearer(get(ADMIN_PATH), oldAdmin)).andExpect(status().isUnauthorized());
        mvc.perform(bearer(get(ADMIN_PATH), access(2, STUDENT_ROLE))).andExpect(status().isForbidden());
        mvc.perform(bearer(grant(2), administrator)).andExpect(status().isOk());
        mvc.perform(bearer(get(ADMIN_PATH), oldAdmin)).andExpect(status().isUnauthorized());
    }

    @Test
    void concurrentCrossRevocationsLeaveOneAdministrator() throws Exception {
        member(1, ADMIN_ROLE, "ACTIVE", false);
        member(2, ADMIN_ROLE, "ACTIVE", false);
        var first = access(1, ADMIN_ROLE);
        var second = access(2, ADMIN_ROLE);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<Integer> one = () -> revokeAfter(start, 2, first);
            Callable<Integer> two = () -> revokeAfter(start, 1, second);
            var outcomes = List.of(pool.submit(one), pool.submit(two));
            start.countDown();
            var a = outcomes.get(0).get(10, TimeUnit.SECONDS);
            var b = outcomes.get(1).get(10, TimeUnit.SECONDS);
            assertThat(List.of(a, b)).contains(200).anyMatch(code -> code == 401 || code == 403);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM APP_MEMBERS WHERE role = 'ROLE_ADMIN'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void policyPersistsAndAppliesToReservationsWhileCancellationLeavesNoShowCountAlone() throws Exception {
        member(1, ADMIN_ROLE, "ACTIVE", false);
        member(2, STUDENT_ROLE, "ACTIVE", false);
        member(3, STUDENT_ROLE, "ACTIVE", false);
        jdbc.update("INSERT INTO seats VALUES (1, 1, 1, 'Test room', 'Y')");
        String administrator = access(1, ADMIN_ROLE);
        String student = access(2, STUDENT_ROLE);
        String policy = "/api/admin/policies/exam-period";
        mvc.perform(bearer(reserve("2026-12-10", "10:00", "14:00"), student)).andExpect(status().isCreated());
        long existingId = jdbc.queryForObject("SELECT reservation_id FROM reservations", Long.class);
        mvc.perform(bearer(put(policy).contentType("application/json").content(EXAM), student)).andExpect(status().isForbidden());
        mvc.perform(bearer(put(policy).contentType("application/json").content(EXAM), administrator))
                .andExpect(status().isOk()).andExpect(jsonPath("$.max_reservation_hours").value(3));
        mvc.perform(bearer(get(policy), administrator)).andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true)).andExpect(jsonPath("$.end_date").value("2026-12-12"));
        assertThat(jdbc.queryForObject("SELECT status FROM reservations WHERE reservation_id = ?", String.class, existingId))
                .isEqualTo("RESERVED");
        mvc.perform(bearer(reserve("2026-12-10", "14:00", "17:30"), student)).andExpect(status().isBadRequest());
        mvc.perform(bearer(reserve("2026-12-12", "14:00", "17:00"), student)).andExpect(status().isBadRequest());
        mvc.perform(bearer(reserve("2026-12-10", "14:00", "17:00"), student)).andExpect(status().isCreated());

        String path = "/api/reservations/" + existingId + "/cancel";
        String cancel = "{\"cancel_reason\":\"STUDENT_SCHEDULE_CHANGE\"}";
        mvc.perform(bearer(patch(path).contentType("application/json").content(cancel), access(3, STUDENT_ROLE)))
                .andExpect(status().isNotFound());
        mvc.perform(bearer(delete("/api/reservations/history/" + existingId), student)).andExpect(status().isBadRequest());
        mvc.perform(bearer(patch(path).contentType("application/json").content(cancel), student)).andExpect(status().isOk());
        mvc.perform(bearer(patch(path).contentType("application/json").content(cancel), student)).andExpect(status().isConflict());
        assertThat(jdbc.queryForMap("""
                SELECT status, cancelled_at, cancelled_by, cancel_reason FROM reservations WHERE reservation_id = ?
                """, existingId)).containsEntry("STATUS", "CANCELLED").containsEntry("CANCELLED_BY", "STUDENT")
                .containsEntry("CANCEL_REASON", "STUDENT_SCHEDULE_CHANGE").containsValue(Timestamp.valueOf(NOW));
        assertThat(jdbc.queryForObject("SELECT noshow_count FROM APP_MEMBERS WHERE id = 2", Integer.class)).isEqualTo(2);

        var stats = "/api/admin/statistics/seats?from=2026-12-10&to=2026-12-10";
        mvc.perform(bearer(get(stats), student)).andExpect(status().isForbidden());
        mvc.perform(bearer(get(stats), administrator)).andExpect(status().isOk())
                .andExpect(jsonPath("$.active_seats").value(1))
                .andExpect(jsonPath("$.days[0].measure.reserved_seat_minutes").value(180))
                .andExpect(jsonPath("$.days[0].measure.checked_in_seat_minutes").value(0))
                .andExpect(jsonPath("$.days[0].hours[4].measure.reserved_seat_minutes").value(0));
    }

    private int revokeAfter(CountDownLatch start, long id, String token) throws Exception {
        start.await();
        return mvc.perform(bearer(delete(revokePath(id)), token)).andReturn().getResponse().getStatus();
    }

    private void member(long id, String role, String status, boolean locked) {
        jdbc.update("INSERT INTO APP_MEMBERS VALUES (?, ?, ?, ?, ?, ?, 2, NULL)",
                id, "fixture-" + id, "검증 계정", role, status, locked ? 1 : 0);
    }

    private String access(long id, String role) {
        String sid = UUID.randomUUID().toString();
        Instant now = Instant.now();
        jdbc.update("INSERT INTO AUTH_SESSIONS VALUES (?, ?, NULL, ?, 0)", sid, id, Timestamp.from(now.plusSeconds(600)));
        return jwt.issue(id, role, sid, "access", now, now.plusSeconds(300));
    }

    private static MockHttpServletRequestBuilder bearer(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token);
    }

    private static String revokePath(long id) { return ADMIN_PATH + "/" + id + "/roles/admin"; }

    private static MockHttpServletRequestBuilder grant(long id) {
        return post(ADMIN_PATH + "/" + id + "/roles").contentType("application/json").content("{\"role\":\"ROLE_ADMIN\"}");
    }

    private static MockHttpServletRequestBuilder reserve(String date, String start, String end) {
        return post("/api/reservations").contentType("application/json").content("""
                {"seat_id":1,"date":"%s","start_time":"%s","end_time":"%s"}
                """.formatted(date, start, end));
    }
}
