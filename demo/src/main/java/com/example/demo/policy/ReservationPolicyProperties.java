package com.example.demo.policy;

import java.time.LocalTime;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 운영시간·슬롯·체크인 창 설정 (app.reservation.policy.*).
 * 예약 가능 일수와 최대 이용시간의 설정 키는 기존 구성을 위해 유지하고, 실행 중 한도는 DB에서 읽는다.
 */
@ConfigurationProperties(prefix = "app.reservation.policy")
public record ReservationPolicyProperties(
        @DefaultValue("7") int maxAdvanceDays,
        @DefaultValue("4") int maxReservationHours,
        @DefaultValue("09:00") LocalTime openTime,
        @DefaultValue("22:00") LocalTime closeTime,
        @DefaultValue("30") int slotMinutes,
        /** 체크인 제한 시간(분). 예약 시작 후 이 시간까지가 '체크인 대기' 구간이다 (US-08, US-09, 설계서 p.10). */
        @DefaultValue("15") int checkInMinutes) {

    public ReservationPolicy toPolicy() {
        return new ReservationPolicy(maxAdvanceDays, maxReservationHours, openTime, closeTime, slotMinutes);
    }
}
