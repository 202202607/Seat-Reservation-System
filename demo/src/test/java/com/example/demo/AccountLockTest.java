package com.example.demo;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

class AccountLockTest {
    final MemberRepository members = mock(MemberRepository.class);
    final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    final JwtService jwt = new JwtService("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=");
    final AuthService auth = new AuthService(members, jdbc, jwt, encoder, 6);
    Member student() {
        Member m = new Member("학생", "202600001", "s@o.cnu.ac.kr", encoder.encode("Library2026!"));
        m.activate(); ReflectionTestUtils.setField(m, "id", 1L);
        when(members.findForLogin("202600001")).thenReturn(Optional.of(m)); return m;
    }
    void wrong(int expectedStatus) {
        assertThatThrownBy(() -> auth.login("202600001", "wrong"))
            .isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode().value()).isEqualTo(expectedStatus));
    }
    @Test void fifthFailureRemainsUnlockedSixthLocks() {
        Member m = student();
        for (int i = 0; i < 5; i++) wrong(401);
        assertThat(m.isLoginLocked()).isFalse(); assertThat(m.getLoginFailedCount()).isEqualTo(5);
        wrong(423);
        assertThat(m.isLoginLocked()).isTrue(); assertThat(m.getLoginFailedCount()).isEqualTo(6);
        verifyNoInteractions(jdbc);
    }
    @Test void correctPasswordCannotUnlockAndNoTimeBasedReleaseExists() {
        Member m = student(); for(int i = 0; i < 6; i++) m.recordLoginFailure(6);
        for(int i = 0; i < 2; i++) assertThatThrownBy(() -> auth.login("202600001", "Library2026!"))
            .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(423));
        assertThat(m.getLoginFailedCount()).isEqualTo(6); verifyNoInteractions(jdbc);
    }
    @Test void successfulLoginResetsConsecutiveFailures() {
        Member m = student(); for(int i = 0; i < 5; i++) m.recordLoginFailure(6);
        auth.login("202600001", "Library2026!");
        assertThat(m.getLoginFailedCount()).isZero(); wrong(401);
        assertThat(m.getLoginFailedCount()).isEqualTo(1);
    }
    @Test void adminUnlockResetsCountAndAllowsLogin() {
        Member m = student(); for(int i = 0; i < 6; i++) m.recordLoginFailure(6);
        when(members.findForUnlock(1L)).thenReturn(Optional.of(m));
        new AccountLockService(members).unlock(1L);
        assertThat(m.isLoginLocked()).isFalse(); assertThat(m.getLoginFailedCount()).isZero();
        assertThat(auth.login("202600001", "Library2026!").accessToken()).isNotBlank();
    }
    @Test void administratorAccountUsesSameLockRule() {
        Member m = Member.admin("관리자", "libadmin", "a@example.com", encoder.encode("Library2026!"));
        when(members.findForLogin("libadmin")).thenReturn(Optional.of(m));
        for(int i = 0; i < 6; i++) assertThatThrownBy(() -> auth.login("libadmin", "wrong")).isInstanceOf(ResponseStatusException.class);
        assertThat(m.isLoginLocked()).isTrue();
    }
    @Test void missingUnlockTargetReturns404() {
        assertThatThrownBy(() -> new AccountLockService(members).unlock(9L))
            .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(404));
    }
}
