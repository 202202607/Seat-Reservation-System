package com.example.demo.penalty;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("app.no-show")
public record NoShowProperties(@DefaultValue("3") int threshold, @DefaultValue("3") int restrictionDays,
                               @DefaultValue("100") int batchSize) {
    public NoShowProperties {
        if (threshold < 1 || restrictionDays < 1 || batchSize < 1 || batchSize > 1000)
            throw new IllegalArgumentException("노쇼 정책 값이 올바르지 않습니다.");
    }
}
