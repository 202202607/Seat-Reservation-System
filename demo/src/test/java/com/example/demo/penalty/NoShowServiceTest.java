package com.example.demo.penalty;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.example.demo.common.BusinessException;
import com.example.demo.policy.PolicyService;
import com.example.demo.seat.SeatStatusChangedEvent;
import java.time.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

class NoShowServiceTest {
    final NoShowRepository repo = mock(NoShowRepository.class);
    final PolicyService policies = mock(PolicyService.class);
    final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    final LocalDateTime start = LocalDateTime.of(2026, 12, 8, 10, 0);
    final NoShowRepository.Candidate candidate = new NoShowRepository.Candidate(11, 1, 3, 1, start);
    @BeforeEach void setup() { lenient().when(policies.checkInWindow()).thenReturn(Duration.ofMinutes(15)); }
    NoShowService at(LocalDateTime time) {
        return new NoShowService(repo, new NoShowProperties(3, 3, 100), policies,
            Clock.fixed(time.atZone(ZoneId.of("Asia/Seoul")).toInstant(), ZoneId.of("Asia/Seoul")), events);
    }
    @Test void exactFifteenMinutesCancelsAndPublishesAfterStateUpdate() {
        when(repo.lockStudent(1)).thenReturn(true);
        when(repo.cancelIfOverdue(11, start.plusMinutes(15), start)).thenReturn(1);
        assertThat(at(start.plusMinutes(15)).cancelOverdue(candidate)).isTrue();
        var order = inOrder(repo, events);
        order.verify(repo).lockStudent(1);
        order.verify(repo).cancelIfOverdue(11, start.plusMinutes(15), start);
        order.verify(repo).increment(1, 3, start.plusMinutes(15).plusDays(3));
        order.verify(events).publishEvent(new SeatStatusChangedEvent(3, 1, start.toLocalDate()));
    }
    @Test void beforeDeadlineDoesNotIncreaseCount() {
        when(repo.lockStudent(1)).thenReturn(true);
        assertThat(at(start.plusMinutes(15).minusNanos(1)).cancelOverdue(candidate)).isFalse();
        verify(repo).cancelIfOverdue(11, start.plusMinutes(15).minusNanos(1), start.minusNanos(1));
        verify(repo, never()).increment(anyLong(), anyInt(), any()); verifyNoInteractions(events);
    }
    @Test void checkedInCancelledOrRepeatedJobHasNoPenalty() {
        when(repo.lockStudent(1)).thenReturn(true);
        var service = at(start.plusMinutes(20));
        assertThat(service.cancelOverdue(candidate)).isFalse(); assertThat(service.cancelOverdue(candidate)).isFalse();
        verify(repo, never()).increment(anyLong(), anyInt(), any()); verifyNoInteractions(events);
    }
    @Test void customThresholdAndDurationAreAppliedToAdminPenaltyToo() {
        when(repo.lockStudent(1)).thenReturn(true);
        var service = new NoShowService(repo, new NoShowProperties(5, 7, 10), policies,
            Clock.fixed(start.toInstant(ZoneOffset.ofHours(9)), ZoneOffset.ofHours(9)), events);
        service.recordPenalty(1); verify(repo).increment(1, 5, start.plusDays(7));
    }
    @Test void resetOnlyChangesCounter() {
        when(repo.lockStudent(1)).thenReturn(true); at(start).resetCount(1);
        verify(repo).lockStudent(1); verify(repo).reset(1); verifyNoMoreInteractions(repo); verifyNoInteractions(events);
    }
    @Test void missingStudentResetReturns404() {
        assertThatThrownBy(() -> at(start).resetCount(1)).isInstanceOf(BusinessException.class);
        verify(repo, never()).reset(anyLong());
    }
    @Test void invalidPolicyIsRejected() {
        assertThatThrownBy(() -> new NoShowProperties(0, 3, 100)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NoShowProperties(3, 0, 100)).isInstanceOf(IllegalArgumentException.class);
    }
}
