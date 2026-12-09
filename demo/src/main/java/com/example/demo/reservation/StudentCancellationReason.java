package com.example.demo.reservation;

import com.example.demo.common.BusinessException;
import java.util.Arrays;
import java.util.List;

public enum StudentCancellationReason {
    STUDENT_SCHEDULE_CHANGE("일정 변경"),
    STUDENT_WRONG_BOOKING("예약 정보 선택 오류"),
    STUDENT_NO_LONGER_NEEDED("좌석 이용 계획 없음"),
    STUDENT_OTHER("기타");

    private final String label;

    StudentCancellationReason(String label) {
        this.label = label;
    }

    public record Option(String code, String label) {}

    static List<Option> options() {
        return Arrays.stream(values()).map(reason -> new Option(reason.name(), reason.label)).toList();
    }

    static StudentCancellationReason require(String code) {
        if (code == null || code.isBlank()) {
            throw BusinessException.badRequest("취소 사유를 선택해 주세요.");
        }
        return Arrays.stream(values()).filter(reason -> reason.name().equals(code)).findFirst()
                .orElseThrow(() -> BusinessException.badRequest("선택할 수 없는 학생 취소 사유입니다."));
    }
}
