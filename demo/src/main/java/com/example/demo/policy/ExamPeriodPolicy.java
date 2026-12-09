package com.example.demo.policy;

import java.time.LocalDate;

record ExamPeriodPolicy(boolean enabled, LocalDate startDate, LocalDate endDate,
                        int maxAdvanceDays, int maxReservationHours) {
    boolean appliesOn(LocalDate date) {
        return enabled && !date.isBefore(startDate) && !date.isAfter(endDate);
    }
}
