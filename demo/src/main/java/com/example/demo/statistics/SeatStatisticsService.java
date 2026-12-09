package com.example.demo.statistics;

import com.example.demo.common.BusinessException;
import com.example.demo.common.RequestDates;
import com.example.demo.common.TimeConfig;
import com.example.demo.policy.ReservationPolicyProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

@Service
public class SeatStatisticsService {
    private final SeatStatisticsRepository repository;
    private final ReservationPolicyProperties operatingHours;
    private final Clock clock;

    SeatStatisticsService(SeatStatisticsRepository repository, ReservationPolicyProperties operatingHours, Clock clock) {
        this.repository = repository;
        this.operatingHours = operatingHours;
        this.clock = clock;
    }

    public record Measure(double capacity_seat_minutes, double reserved_seat_minutes,
                          double checked_in_seat_minutes, Double reservation_rate_percent,
                          Double check_in_based_rate_percent) {}

    public record Hour(String start_time, String end_time, Measure measure) {}
    public record Day(String date, Measure measure, List<Hour> hours) {}
    public record Report(String from, String to, String time_zone, String as_of, String open_time, String close_time,
                         long active_seats, List<Day> days) {}

    public Report query(String from, String to) {
        LocalDate first = RequestDates.require(from, "조회 시작일");
        LocalDate last = RequestDates.require(to, "조회 종료일");
        if (last.isBefore(first)) throw BusinessException.badRequest("조회 종료일은 시작일보다 빠를 수 없습니다.");
        if (ChronoUnit.DAYS.between(first, last) >= 31) {
            throw BusinessException.badRequest("조회 기간은 최대 31일입니다.");
        }

        var open = operatingHours.openTime();
        var close = operatingHours.closeTime();
        LocalDateTime now = LocalDateTime.now(clock);
        NavigableMap<LocalDateTime, Bucket> hours = new TreeMap<>();
        for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
            LocalDateTime closing = day.atTime(close);
            for (LocalDateTime start = day.atTime(open); start.isBefore(closing); ) {
                LocalDateTime key = start.truncatedTo(ChronoUnit.HOURS);
                LocalDateTime end = earlier(key.plusHours(1), closing);
                hours.put(key, new Bucket(start, end));
                start = end;
            }
        }

        long activeSeats = 0;
        Long seatId = null;
        LocalDateTime reservedThrough = null;
        LocalDateTime checkedInThrough = null;
        for (var interval : repository.findActiveSeatsWithReservations(first.atTime(open), last.atTime(close))) {
            if (seatId == null || seatId != interval.seatId()) {
                seatId = interval.seatId();
                activeSeats++;
                reservedThrough = null;
                checkedInThrough = null;
            }
            if (interval.start() == null || interval.end() == null) continue;
            reservedThrough = addInterval(hours, interval.start(), interval.end(), reservedThrough, false);
            if (interval.checkedIn()) {
                checkedInThrough = addInterval(hours, interval.start(), earlier(interval.end(), now), checkedInThrough, true);
            }
        }

        List<Day> days = new ArrayList<>();
        for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
            List<Hour> byHour = new ArrayList<>();
            double capacity = 0;
            double reserved = 0;
            double checkedIn = 0;
            for (Bucket bucket : hours.subMap(day.atStartOfDay(), day.plusDays(1).atStartOfDay()).values()) {
                double hourCapacity = activeSeats * minutesBetween(bucket.start, bucket.end);
                byHour.add(new Hour(bucket.start.toLocalTime().toString(), bucket.end.toLocalTime().toString(),
                        measure(hourCapacity, bucket.reserved, bucket.checkedIn)));
                capacity += hourCapacity;
                reserved += bucket.reserved;
                checkedIn += bucket.checkedIn;
            }
            days.add(new Day(day.toString(), measure(capacity, reserved, checkedIn), byHour));
        }
        return new Report(from, to, TimeConfig.ZONE.getId(), now.atZone(TimeConfig.ZONE).toOffsetDateTime().toString(),
                open.toString(), close.toString(), activeSeats, days);
    }

    /** Rows for one seat are ordered by start. Keep the union to avoid double-counting older overlapping data. */
    private static LocalDateTime addInterval(NavigableMap<LocalDateTime, Bucket> buckets, LocalDateTime start,
                                             LocalDateTime end, LocalDateTime through, boolean checkedIn) {
        if (through != null) start = later(start, through);
        if (!start.isBefore(end)) return through;
        for (Bucket bucket : buckets.subMap(start.truncatedTo(ChronoUnit.HOURS), true, end, false).values()) {
            double minutes = minutesBetween(later(start, bucket.start), earlier(end, bucket.end));
            if (checkedIn) bucket.checkedIn += minutes;
            else bucket.reserved += minutes;
        }
        return end;
    }

    private static Measure measure(double capacity, double reserved, double checkedIn) {
        return new Measure(capacity, reserved, checkedIn, capacity == 0 ? null : 100 * reserved / capacity,
                capacity == 0 ? null : 100 * checkedIn / capacity);
    }

    private static double minutesBetween(LocalDateTime start, LocalDateTime end) {
        if (!end.isAfter(start)) return 0;
        Duration elapsed = Duration.between(start, end);
        return elapsed.getSeconds() / 60.0 + elapsed.getNano() / 60_000_000_000.0;
    }

    private static LocalDateTime earlier(LocalDateTime a, LocalDateTime b) { return a.isBefore(b) ? a : b; }
    private static LocalDateTime later(LocalDateTime a, LocalDateTime b) { return a.isAfter(b) ? a : b; }

    private static class Bucket {
        final LocalDateTime start;
        final LocalDateTime end;
        double reserved;
        double checkedIn;

        Bucket(LocalDateTime start, LocalDateTime end) {
            this.start = start;
            this.end = end;
        }
    }
}
