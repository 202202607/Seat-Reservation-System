package com.example.demo;

import static org.assertj.core.api.Assertions.*;
import com.example.demo.penalty.*;
import com.example.demo.policy.PolicyService;
import com.example.demo.reservation.*;
import com.example.demo.seat.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/** 명시적으로 지정한 로컬 테스트 Oracle에서만 실행. 만든 행만 정리한다. */
@EnabledIfEnvironmentVariable(named = "RUN_ORACLE_TESTS", matches = "true")
@SpringBootTest(properties = {
    "spring.datasource.url=${ORACLE_TEST_URL}", "spring.datasource.username=${ORACLE_TEST_USER}",
    "spring.datasource.password=${ORACLE_TEST_PASSWORD}", "spring.jpa.hibernate.ddl-auto=none",
    "spring.jpa.show-sql=false", "spring.mail.username=local", "spring.mail.password=local",
    "app.no-show.enabled=false"
})
@Import(OracleAccountPenaltyTest.TimeConfiguration.class)
class OracleAccountPenaltyTest {
    static class MutableClock extends Clock {
        volatile Instant instant;
        public ZoneId getZone() { return ZoneId.of("Asia/Seoul"); }
        public Clock withZone(ZoneId zone) { return Clock.fixed(instant, zone); }
        public Instant instant() { return instant; }
        void set(LocalDateTime time) { instant = time.atZone(getZone()).toInstant(); }
    }
    @TestConfiguration static class TimeConfiguration {
        @Bean @Primary MutableClock testClock() { return new MutableClock(); }
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberRepository members;
    @Autowired AuthService auth;
    @Autowired AccountLockService accounts;
    @Autowired NoShowService noShows;
    @Autowired NoShowRepository noShowRepository;
    @Autowired PolicyService policies;
    @Autowired SeatService seats;
    @Autowired ReservationService reservations;
    @Autowired MutableClock clock;
    @Autowired PlatformTransactionManager transactions;
    @Autowired BCryptPasswordEncoder encoder;
    long userId, seatId;
    String loginId;
    LocalDateTime start = LocalDateTime.of(2030, 1, 15, 10, 0);
    @BeforeEach void seed() {
        clock.set(start);
        loginId = String.valueOf(ThreadLocalRandom.current().nextInt(800000000, 899999999));
        Member m = new Member("AC 검증", loginId, loginId + "@o.cnu.ac.kr", encoder.encode("Library2026!"));
        m.activate(); userId = new TransactionTemplate(transactions).execute(s -> members.saveAndFlush(m).getId());
        jdbc.update("INSERT INTO seats (seat_number, floor, room_name, is_active) VALUES (?, ?, ?, 'Y')",
            Integer.parseInt(loginId), 99, "AC Test");
        seatId = jdbc.queryForObject("SELECT seat_id FROM seats WHERE floor = 99 AND seat_number = ?", Long.class, Integer.parseInt(loginId));
    }
    @AfterEach void cleanup() {
        jdbc.update("DELETE FROM reservations WHERE user_id = ?", userId);
        jdbc.update("DELETE FROM AUTH_SESSIONS WHERE member_id = ?", userId);
        jdbc.update("DELETE FROM APP_MEMBERS WHERE id = ?", userId);
        jdbc.update("DELETE FROM seats WHERE seat_id = ?", seatId);
    }
    long booking(String state) {
        jdbc.update("INSERT INTO reservations (seat_id,user_id,start_time,end_time,status) VALUES (?,?,?,?,?)",
            seatId,userId,Timestamp.valueOf(start),Timestamp.valueOf(start.plusHours(1)),state);
        return jdbc.queryForObject("SELECT MAX(reservation_id) FROM reservations WHERE user_id = ?", Long.class,userId);
    }
    String state(long id) { return jdbc.queryForObject("SELECT status FROM reservations WHERE reservation_id = ?",String.class,id); }
    int count() { return jdbc.queryForObject("SELECT noshow_count FROM APP_MEMBERS WHERE id = ?",Integer.class,userId); }
    LocalDateTime until() { return jdbc.queryForObject("SELECT restricted_until FROM APP_MEMBERS WHERE id = ?",Timestamp.class,userId).toLocalDateTime(); }
    void scan() {
        // 기존 데모 예약을 변경하지 않도록 이번 테스트의 회원 예약만 스캔 대상으로 전달한다.
        var owned = new NoShowRepository(jdbc) {
            @Override public List<Candidate> overdueAfter(LocalDateTime cutoff, int limit, long afterId) {
                return super.overdueAfter(cutoff, 1000, afterId).stream().filter(c -> c.userId() == userId).toList();
            }
        };
        new NoShowScheduler(owned,noShows,new NoShowProperties(3,3,100),policies,clock).scan();
    }
    int wrong() { try { auth.login(loginId,"wrong"); return 200; } catch(ResponseStatusException e) { return e.getStatusCode().value(); } }
    @Test void failedLoginTransactionCommitsAndManualUnlockWorks() {
        for(int i=0;i<5;i++) assertThat(wrong()).isEqualTo(401);
        assertThat(wrong()).isEqualTo(423);
        assertThat(jdbc.queryForObject("SELECT login_failed_count FROM APP_MEMBERS WHERE id=?",Integer.class,userId)).isEqualTo(6);
        assertThatThrownBy(() -> auth.login(loginId,"Library2026!")).isInstanceOf(ResponseStatusException.class);
        clock.set(start.plusYears(1));
        assertThat(wrong()).isEqualTo(423);
        accounts.unlock(userId);
        assertThat(auth.login(loginId,"Library2026!").accessToken()).isNotBlank();
    }
    @Test void parallelLoginFailuresDoNotLoseUpdates() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            var calls = new ArrayList<Callable<Integer>>(); for(int i=0;i<6;i++) calls.add(this::wrong);
            var result = pool.invokeAll(calls);
            var statuses = new ArrayList<Integer>();for(var f:result) statuses.add(f.get(20,TimeUnit.SECONDS));
            assertThat(statuses).containsOnly(401,423).contains(423);
            assertThat(jdbc.queryForObject("SELECT login_failed_count FROM APP_MEMBERS WHERE id=?",Integer.class,userId)).isEqualTo(6);
        } finally { pool.shutdownNow(); }
    }
    @Test void schedulerBoundaryAndRepeatedRunAreIdempotent() {
        long id=booking("RESERVED");clock.set(start.plusMinutes(15).minusSeconds(1));scan();
        assertThat(state(id)).isEqualTo("RESERVED");assertThat(count()).isZero();
        clock.set(start.plusMinutes(15));scan();
        assertThat(state(id)).isEqualTo("AUTO_CANCELLED");assertThat(count()).isEqualTo(1);
        scan();assertThat(count()).isEqualTo(1);
        assertThat(seats.getCurrentSeatStatus().stream().filter(s -> s.seat().seatId()==seatId).findFirst().orElseThrow().status()).isEqualTo(SeatStatus.AVAILABLE);
    }
    @Test void checkedInAndCancelledAreExcluded() {
        long checked=booking("CHECKED_IN"), cancelled=booking("CANCELLED");clock.set(start.plusMinutes(20));scan();
        assertThat(state(checked)).isEqualTo("CHECKED_IN");assertThat(state(cancelled)).isEqualTo("CANCELLED");assertThat(count()).isZero();
    }
    @Test void thirdNoShowRestrictsThenExpiresAtExactDeadline() {
        jdbc.update("UPDATE APP_MEMBERS SET noshow_count=2 WHERE id=?",userId);
        booking("RESERVED");clock.set(start.plusMinutes(15));scan();
        LocalDateTime release=start.plusMinutes(15).plusDays(3);
        assertThat(count()).isEqualTo(3);assertThat(until()).isEqualTo(release);
        TimeSlot slot=new TimeSlot(start.plusDays(1),start.plusDays(1).plusHours(1));
        assertThatThrownBy(() -> reservations.createReservation(userId,seatId,slot)).hasMessageContaining(release.toString());
        clock.set(release.minusSeconds(1));
        assertThatThrownBy(() -> reservations.createReservation(userId,seatId,new TimeSlot(release.plusDays(1).withMinute(0),release.plusDays(1).withMinute(0).plusHours(1)))).hasMessageContaining("제한 해제");
        clock.set(release);
        assertThat(reservations.createReservation(userId,seatId,new TimeSlot(release.plusDays(1).withMinute(0),release.plusDays(1).withMinute(0).plusHours(1))).reservationId()).isPositive();
    }
    @Test void resetKeepsRestrictionAndHistoryAndIsRepeatable() {
        booking("AUTO_CANCELLED");jdbc.update("UPDATE APP_MEMBERS SET noshow_count=4,restricted_until=? WHERE id=?",Timestamp.valueOf(start.plusDays(5)),userId);
        noShows.resetCount(userId);noShows.resetCount(userId);
        assertThat(count()).isZero();assertThat(until()).isEqualTo(start.plusDays(5));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reservations WHERE user_id=?",Integer.class,userId)).isEqualTo(1);
    }
    @Test void parallelSchedulersIncreaseCountOnlyOnce() throws Exception {
        booking("RESERVED");clock.set(start.plusMinutes(20));
        var candidate=noShowRepository.overdue(start.plusMinutes(5),100).stream().filter(c -> c.userId()==userId).findFirst().orElseThrow();
        ExecutorService pool=Executors.newFixedThreadPool(2);
        try { var results=pool.invokeAll(List.<Callable<Boolean>>of(() -> noShows.cancelOverdue(candidate),() -> noShows.cancelOverdue(candidate)));
            int successes=0;for(var f:results)if(f.get(20,TimeUnit.SECONDS))successes++;assertThat(successes).isEqualTo(1);
        }finally{pool.shutdownNow();}
        assertThat(count()).isEqualTo(1);
    }
    @Test void longerManualRestrictionIsNotShortenedByPenalty() {
        jdbc.update("UPDATE APP_MEMBERS SET noshow_count=2,restricted_until=? WHERE id=?",Timestamp.valueOf(start.plusDays(10)),userId);
        noShows.recordPenalty(userId);assertThat(count()).isEqualTo(3);assertThat(until()).isEqualTo(start.plusDays(10));
    }
    @Test void checkInRacingWithNoShowHasOneWinningState() throws Exception {
        long id=booking("RESERVED");String token="A".repeat(43);
        String hash=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(token.getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
        jdbc.update("UPDATE reservations SET check_in_token_hash=?,check_in_token_expires_at=? WHERE reservation_id=?",
            hash,Timestamp.valueOf(start.plusMinutes(15)),id);
        var jwt=org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test").header("alg","HS256").subject(String.valueOf(userId)).build();
        var principal=new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt,
            List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_STUDENT")));
        var controller=new ReservationCheckInController(jdbc,policies,
            Clock.fixed(start.plusMinutes(15).minusSeconds(1).toInstant(ZoneOffset.ofHours(9)),ZoneOffset.ofHours(9)), event -> {});
        clock.set(start.plusMinutes(15));
        var candidate=new NoShowRepository.Candidate(id,userId,seatId,99,start);
        ExecutorService pool=Executors.newFixedThreadPool(2);
        try {
            var results=pool.invokeAll(List.<Callable<Boolean>>of(() -> {
                try {
                    new TransactionTemplate(transactions).executeWithoutResult(tx -> controller.checkIn(principal,jwt,id,new ReservationCheckInController.CheckInRequest(token)));
                    return true;
                } catch(ResponseStatusException e) { assertThat(e.getStatusCode().value()).isEqualTo(409);return false; }
            }, () -> noShows.cancelOverdue(candidate)));
            int winners=0;for(var f:results)if(f.get(20,TimeUnit.SECONDS))winners++;
            assertThat(winners).isEqualTo(1);
        } finally { pool.shutdownNow(); }
        assertThat(state(id)).isIn("CHECKED_IN","AUTO_CANCELLED");
        assertThat(count()).isEqualTo(state(id).equals("AUTO_CANCELLED") ? 1 : 0);
    }
    @Test void transactionFailureRollsBackCancellationAndCounterTogether() {
        long id=booking("RESERVED");clock.set(start.plusMinutes(20));
        var service=new NoShowService(noShowRepository,new NoShowProperties(3,3,100),policies,clock,
            event -> { throw new IllegalStateException("simulated event failure"); });
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(tx ->
            service.cancelOverdue(new NoShowRepository.Candidate(id,userId,seatId,99,start))))
            .isInstanceOf(IllegalStateException.class);
        assertThat(state(id)).isEqualTo("RESERVED");assertThat(count()).isZero();
    }

}
