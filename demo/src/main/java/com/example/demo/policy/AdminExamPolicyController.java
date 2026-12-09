package com.example.demo.policy;

import com.example.demo.common.BusinessException;
import tools.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/policies/exam-period")
public class AdminExamPolicyController {
    private final PolicyService policies;

    AdminExamPolicyController(PolicyService policies) {
        this.policies = policies;
    }

    public record ExamPolicyView(Boolean enabled, String start_date, String end_date,
                                 Integer max_advance_days, Integer max_reservation_hours) {
        static ExamPolicyView of(ExamPeriodPolicy policy) {
            return new ExamPolicyView(policy.enabled(), policy.startDate() == null ? null : policy.startDate().toString(),
                    policy.endDate() == null ? null : policy.endDate().toString(),
                    policy.maxAdvanceDays(), policy.maxReservationHours());
        }
    }

    @GetMapping
    public ExamPolicyView get() {
        return ExamPolicyView.of(policies.getExamPeriod());
    }

    @PutMapping
    public ExamPolicyView save(@RequestBody JsonNode request) {
        JsonNode enabled = request.path("enabled");
        if (!enabled.isBoolean()) throw BusinessException.badRequest("활성 여부는 true 또는 false로 입력해 주세요.");
        return ExamPolicyView.of(policies.saveExamPeriod(enabled.booleanValue(), date(request, "start_date"),
                date(request, "end_date"), integer(request, "max_advance_days"), integer(request, "max_reservation_hours")));
    }

    private static Integer integer(JsonNode request, String key) {
        JsonNode value = request.path(key);
        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw BusinessException.badRequest(key + " 값은 정수여야 합니다.");
        }
        return value.intValue();
    }

    private static String date(JsonNode request, String key) {
        JsonNode value = request.path(key);
        if (value.isMissingNode() || value.isNull()) return null;
        if (!value.isString()) {
            throw BusinessException.badRequest(
                key + " 값은 YYYY-MM-DD 형식이어야 합니다."
            );
        }
        return value.stringValue();
    }
}
