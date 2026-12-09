package com.example.demo.policy;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.demo.ApiExceptionHandler;
import com.example.demo.common.BusinessException;
import com.example.demo.common.TimeConfig;
import com.example.demo.reservation.ReservationRepository;
import com.example.demo.reservation.ReservationService;
import com.example.demo.reservation.TimeSlot;
import com.example.demo.seat.Seat;
import com.example.demo.seat.SeatRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ExamPeriodPolicyTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 9);
    private static final String START = "2026-12-10";
    private static final String END = "2026-12-12";
    private final Clock clock = Clock.fixed(TODAY.atTime(8, 0).atZone(TimeConfig.ZONE).toInstant(), TimeConfig.ZONE);
    private final PolicyRepository repository = mock(PolicyRepository.class);
    private final ReservationPolicyProperties configuration =
            new ReservationPolicyProperties(6, 5, LocalTime.of(9, 0), LocalTime.of(22, 0), 30, 15);
    private final PolicyService policies = new PolicyService(configuration, repository);
    private final AtomicReference<ExamPeriodPolicy> stored =
            new AtomicReference<>(new ExamPeriodPolicy(false, null, null, 1, 3));

    @BeforeEach
    void setup() {
        when(repository.findPolicies()).thenAnswer(call ->
                new PolicyRepository.StoredPolicies(new PolicyRepository.Limits(7, 4), stored.get()));
    }

    @Test
    void choosesByVisitDateWithBothEndpointsIncluded() {
        assertThat(policies.getPolicy(TODAY.plusDays(1)).maxReservationHours()).isEqualTo(4);
        stored.set(new ExamPeriodPolicy(true, TODAY.plusDays(1), TODAY.plusDays(3), 1, 3));
        assertThat(policies.getPolicy(TODAY).maxReservationHours()).isEqualTo(4);
        assertThat(policies.getPolicy(TODAY.plusDays(1)).maxReservationHours()).isEqualTo(3);
        assertThat(policies.getPolicy(TODAY.plusDays(3)).maxAdvanceDays()).isEqualTo(1);
        assertThat(policies.getPolicy(TODAY.plusDays(4)).maxAdvanceDays()).isEqualTo(7);

        var calendar = policies.getBookingCalendar(TODAY.plusDays(1), TODAY);
        assertThat(calendar.bookableDates()).containsExactly("2026-12-09", START,
                "2026-12-13", "2026-12-14", "2026-12-15", "2026-12-16");
        assertThat(calendar.policy().openTime()).isEqualTo(configuration.openTime());
        assertThat(calendar.policy().closeTime()).isEqualTo(configuration.closeTime());
        assertThat(calendar.policy().slotMinutes()).isEqualTo(configuration.slotMinutes());
        assertThat(policies.checkInWindow()).isEqualTo(Duration.ofMinutes(15));
    }

    @Test
    void savedLimitsAffectNewReservationsAndLeaveExistingRowsUntouched() {
        doAnswer(call -> { stored.set(call.getArgument(0)); return null; }).when(repository).saveExam(any());
        ReservationRepository reservations = mock(ReservationRepository.class);
        SeatRepository seats = mock(SeatRepository.class);
        when(reservations.lockMember(7)).thenReturn(true);
        when(seats.findByIdForUpdate(1)).thenReturn(Optional.of(new Seat(1, 1, 1, "A", true)));
        when(reservations.insertReserved(eq(7L), eq(1L), any())).thenReturn(11L, 12L, 13L);
        var service = new ReservationService(reservations, seats, policies, event -> {}, clock);

        TimeSlot fourHours = TimeSlot.parse(START, "10:00", "14:00");
        var existing = service.createReservation(7, 1, fourHours);
        clearInvocations(reservations, seats);

        var saved = policies.saveExamPeriod(true, START, END, 1, 3);
        assertThat(policies.getExamPeriod()).isEqualTo(saved);
        verifyNoInteractions(reservations, seats);
        assertThat(existing.slot()).isEqualTo(fourHours);
        assertThatThrownBy(() -> service.createReservation(7, 1, fourHours))
                .isInstanceOf(BusinessException.class).hasMessageContaining("최대 3시간");
        assertThatThrownBy(() -> service.createReservation(7, 1, TimeSlot.parse(END, "10:00", "13:00")))
                .isInstanceOf(BusinessException.class).hasMessageContaining("오늘~+1일");
        assertThatThrownBy(() -> service.createReservation(7, 1, TimeSlot.parse(START, "10:00", "13:30")))
                .isInstanceOf(BusinessException.class).hasMessageContaining("최대 3시간");
        assertThatThrownBy(() -> service.createReservation(7, 1, TimeSlot.parse("2026-12-17", "10:00", "14:00")))
                .isInstanceOf(BusinessException.class).hasMessageContaining("오늘~+7일");
        verifyNoInteractions(reservations, seats);
        assertThat(service.createReservation(7, 1, TimeSlot.parse(START, "10:00", "13:00")).reservationId()).isEqualTo(12);
        assertThat(service.createReservation(7, 1, TimeSlot.parse("2026-12-16", "10:00", "14:00")).reservationId()).isEqualTo(13);
    }

    @Test
    void invalidValuesDoNotWrite() {
        assertThatThrownBy(() -> policies.saveExamPeriod(null, START, END, 1, 3)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> policies.saveExamPeriod(true, null, END, 1, 3)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> policies.saveExamPeriod(false, START, null, 1, 3)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> policies.saveExamPeriod(true, END, START, 1, 3)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> policies.saveExamPeriod(true, "2026-02-29", END, 1, 3)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> policies.saveExamPeriod(true, START, END, -1, 3)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> policies.saveExamPeriod(true, START, END, 8, 3)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> policies.saveExamPeriod(true, START, END, 1, 0)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> policies.saveExamPeriod(true, START, END, 1, 5)).isInstanceOf(BusinessException.class);
        var unusualSlots = new PolicyService(new ReservationPolicyProperties(7, 4,
                LocalTime.of(9, 0), LocalTime.of(11, 0), 45, 15), repository);
        assertThatThrownBy(() -> unusualSlots.saveExamPeriod(true, START, END, 1, 1)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> unusualSlots.saveExamPeriod(true, START, END, 1, 3)).isInstanceOf(BusinessException.class);
        verify(repository, never()).saveExam(any());
    }

    @Test
    void rejectsFractionalJsonLimits() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new AdminExamPolicyController(policies))
                .setControllerAdvice(new ApiExceptionHandler()).build();
        mvc.perform(put("/api/admin/policies/exam-period").contentType("application/json")
                .content("""
                        {"enabled":true,"start_date":"2026-12-10","end_date":"2026-12-12",
                        "max_advance_days":1.5,"max_reservation_hours":3}
                        """)).andExpect(status().isBadRequest());
        verifyNoInteractions(repository);
    }
}
