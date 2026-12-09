package com.example.demo.policy;

import com.example.demo.common.BusinessException;
import com.example.demo.common.RequestDates;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PolicyService {
    private final ReservationPolicyProperties defaults;
    private final PolicyRepository repository;

    public PolicyService(ReservationPolicyProperties defaults, PolicyRepository repository) {
        this.defaults = defaults;
        this.repository = repository;
    }

    public record BookingCalendar(ReservationPolicy policy, List<String> bookableDates) {}

    public ReservationPolicy getPolicy(LocalDate date) {
        return policyOn(repository.findPolicies(), date);
    }

    public BookingCalendar getBookingCalendar(LocalDate date, LocalDate today) {
        var stored = repository.findPolicies();
        int horizon = Math.max(stored.normal().maxAdvanceDays(), stored.exam().maxAdvanceDays());
        List<String> dates = today.datesUntil(today.plusDays(horizon + 1L))
                .filter(day -> !day.isAfter(policyOn(stored, day).lastBookableDate(today)))
                .map(LocalDate::toString)
                .toList();
        return new BookingCalendar(policyOn(stored, date), dates);
    }

    private ReservationPolicy policyOn(PolicyRepository.StoredPolicies stored, LocalDate date) {
        ExamPeriodPolicy exam = stored.exam();
        int advanceDays = exam.appliesOn(date) ? exam.maxAdvanceDays() : stored.normal().maxAdvanceDays();
        int hours = exam.appliesOn(date) ? exam.maxReservationHours() : stored.normal().maxReservationHours();
        return new ReservationPolicy(advanceDays, hours, defaults.openTime(), defaults.closeTime(), defaults.slotMinutes());
    }

    public Duration checkInWindow() {
        return Duration.ofMinutes(defaults.checkInMinutes());
    }

    ExamPeriodPolicy getExamPeriod() {
        return repository.findPolicies().exam();
    }

    @Transactional
    public ExamPeriodPolicy saveExamPeriod(Boolean enabled, String startDate, String endDate,
                                          Integer advanceDays, Integer hours) {
        if (enabled == null || advanceDays == null || hours == null) {
            throw BusinessException.badRequest("활성 여부, 예약 가능 일수, 최대 이용시간을 입력해 주세요.");
        }
        LocalDate start = null;
        LocalDate end = null;
        if (enabled || startDate != null || endDate != null) {
            start = RequestDates.require(startDate, "시작일");
            end = RequestDates.require(endDate, "종료일");
            if (end.isBefore(start)) throw BusinessException.badRequest("종료일은 시작일보다 빠를 수 없습니다.");
        }
        var normal = repository.findPolicies().normal();
        if (advanceDays < 0 || advanceDays > normal.maxAdvanceDays()) {
            throw BusinessException.badRequest("예약 가능 일수는 0~%d일이어야 합니다.".formatted(normal.maxAdvanceDays()));
        }

        int slotSeconds = defaults.slotMinutes() * 60;
        int firstSlot = Math.ceilDiv(defaults.openTime().toSecondOfDay(), slotSeconds);
        int lastSlot = defaults.closeTime().toSecondOfDay() / slotSeconds;
        long maxHours = Math.min((long) (lastSlot - firstSlot) * slotSeconds / 3600, normal.maxReservationHours());
        long minutes = hours * 60L;
        if (hours < 1 || hours > maxHours || minutes % defaults.slotMinutes() != 0) {
            throw BusinessException.badRequest(
                    "최대 이용시간은 1~%d시간 중 %d분 슬롯 단위에 맞아야 합니다.".formatted(maxHours, defaults.slotMinutes()));
        }
        ExamPeriodPolicy updated = new ExamPeriodPolicy(enabled, start, end, advanceDays, hours);
        repository.saveExam(updated);
        return updated;
    }
}
