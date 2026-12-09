package com.example.demo.statistics;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.example.demo.common.BusinessException;
import com.example.demo.common.TimeConfig;
import com.example.demo.policy.ReservationPolicyProperties;
import com.example.demo.statistics.SeatStatisticsRepository.SeatInterval;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class SeatStatisticsServiceTest {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 9);
    private static final String DATE = DAY.toString();
    private final SeatStatisticsRepository repository = mock(SeatStatisticsRepository.class);
    private final SeatStatisticsService statistics = new SeatStatisticsService(repository,
            new ReservationPolicyProperties(7, 4, LocalTime.of(9, 0), LocalTime.of(12, 0), 30, 15),
            Clock.fixed(at(11, 15).atZone(TimeConfig.ZONE).toInstant(), TimeConfig.ZONE));

    @Test
    void handCalculatedIntervalsAndUnion() {
        when(repository.findActiveSeatsWithReservations(at(9, 0), at(12, 0))).thenReturn(List.of(
                new SeatInterval(1, at(8, 45), at(9, 15), false),
                new SeatInterval(1, at(9, 30), at(10, 30), false),
                new SeatInterval(1, at(10, 0), at(10, 45), false),
                new SeatInterval(2, at(10, 0), at(11, 30), true)));
        var report = statistics.query(DATE, DATE);
        assertThat(report.active_seats()).isEqualTo(2);
        var day = report.days().getFirst();
        assertThat(day.hours()).extracting(hour -> hour.measure().reserved_seat_minutes())
                .containsExactly(45.0, 105.0, 30.0);
        assertThat(day.hours()).extracting(hour -> hour.measure().checked_in_seat_minutes())
                .containsExactly(0.0, 60.0, 15.0);
        assertThat(day.measure().capacity_seat_minutes()).isEqualTo(360);
        assertThat(day.measure().reservation_rate_percent()).isEqualTo(50);
        assertThat(day.measure().check_in_based_rate_percent()).isCloseTo(20.83333, within(0.00001));
    }

    @Test
    void exactBoundariesAndClosingTimeClipEachHour() {
        when(repository.findActiveSeatsWithReservations(at(9, 0), at(12, 0))).thenReturn(List.of(
                new SeatInterval(1, at(8, 0), at(9, 0), false),
                new SeatInterval(1, at(10, 0), at(11, 0), false),
                new SeatInterval(1, at(11, 45), at(12, 15), false)));
        assertThat(statistics.query(DATE, DATE).days().getFirst().hours())
                .extracting(hour -> hour.measure().reserved_seat_minutes()).containsExactly(0.0, 60.0, 15.0);
    }

    @Test
    void emptyReservationsAndZeroCapacityDiffer() {
        when(repository.findActiveSeatsWithReservations(at(9, 0), at(12, 0)))
                .thenReturn(List.of(new SeatInterval(1, null, null, false))).thenReturn(List.of());
        var empty = statistics.query(DATE, DATE).days().getFirst().measure();
        assertThat(empty.capacity_seat_minutes()).isEqualTo(180);
        assertThat(empty.reservation_rate_percent()).isZero();
        var zero = statistics.query(DATE, DATE).days().getFirst().measure();
        assertThat(zero.capacity_seat_minutes()).isZero();
        assertThat(zero.reservation_rate_percent()).isNull();
        assertThat(zero.check_in_based_rate_percent()).isNull();
    }

    @Test
    void rejectsInvalidReversedAndOverlongDatesBeforeQuerying() {
        assertThatThrownBy(() -> statistics.query("2026-11-31", DATE)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> statistics.query(DATE, "2026-12-08")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> statistics.query(DATE, DAY.plusDays(31).toString())).isInstanceOf(BusinessException.class);
        verifyNoInteractions(repository);
        assertThat(statistics.query(DATE, DAY.plusDays(30).toString()).days()).hasSize(31);
    }

    private static LocalDateTime at(int hour, int minute) {
        return DAY.atTime(hour, minute);
    }
}
