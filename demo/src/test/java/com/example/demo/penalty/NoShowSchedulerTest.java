package com.example.demo.penalty;

import static org.mockito.Mockito.*;
import com.example.demo.policy.PolicyService;
import java.time.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class NoShowSchedulerTest {
    @Test void scansNextPageEvenWhenOneReservationFails() {
        var repository=mock(NoShowRepository.class);var service=mock(NoShowService.class);var policies=mock(PolicyService.class);
        var now=LocalDateTime.of(2030,1,15,10,20);var cutoff=now.minusMinutes(15);
        var a=new NoShowRepository.Candidate(1,1,1,1,cutoff);
        var b=new NoShowRepository.Candidate(2,2,2,1,cutoff);
        when(policies.checkInWindow()).thenReturn(Duration.ofMinutes(15));
        when(repository.overdueAfter(cutoff,1,0)).thenReturn(List.of(a));
        when(repository.overdueAfter(cutoff,1,1)).thenReturn(List.of(b));
        when(repository.overdueAfter(cutoff,1,2)).thenReturn(List.of());
        when(service.cancelOverdue(a)).thenThrow(new IllegalStateException("test failure"));
        new NoShowScheduler(repository,service,new NoShowProperties(3,3,1),policies,
            Clock.fixed(now.toInstant(ZoneOffset.UTC),ZoneOffset.UTC)).scan();
        verify(service).cancelOverdue(a);verify(service).cancelOverdue(b);verify(repository).overdueAfter(cutoff,1,2);
    }
}
