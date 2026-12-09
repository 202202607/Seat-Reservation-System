package com.example.demo.common;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

public final class RequestDates {
    private RequestDates() {}

    public static LocalDate require(String value, String field) {
        if (value != null && value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
            try {
                LocalDate date = LocalDate.parse(value);
                if (date.getYear() > 0) return date;
            } catch (DateTimeParseException ignored) {
                // Use the same API response for invalid dates and invalid formats.
            }
        }
        throw BusinessException.badRequest(field + "은(는) YYYY-MM-DD 형식의 유효한 날짜여야 합니다.");
    }
}
