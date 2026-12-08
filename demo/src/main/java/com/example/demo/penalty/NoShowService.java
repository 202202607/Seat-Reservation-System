package com.example.demo.penalty;

import com.example.demo.common.BusinessException;
import com.example.demo.policy.PolicyService;
import com.example.demo.seat.SeatStatusChangedEvent;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NoShowService {
    private final NoShowRepository repository;
    private final NoShowProperties policy;
    private final PolicyService reservationPolicy;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    public NoShowService(NoShowRepository repository, NoShowProperties policy, PolicyService reservationPolicy,
                         Clock clock, ApplicationEventPublisher events) {
        this.repository = repository; this.policy = policy; this.reservationPolicy = reservationPolicy;
        this.clock = clock; this.events = events;
    }
    /** 예약별 트랜잭션. 상태 변경에 성공한 처리만 노쇼 횟수를 늘린다. */
    @Transactional
    public boolean cancelOverdue(NoShowRepository.Candidate candidate) {
        if (!repository.lockStudent(candidate.userId())) return false;
        LocalDateTime now = LocalDateTime.now(clock);
        if (repository.cancelIfOverdue(candidate.id(), now, now.minus(reservationPolicy.checkInWindow())) != 1)
            return false;
        repository.increment(candidate.userId(), policy.threshold(), now.plusDays(policy.restrictionDays()));
        events.publishEvent(new SeatStatusChangedEvent(candidate.seatId(), candidate.floor(), candidate.start().toLocalDate()));
        return true;
    }
    /** 관리자 강제 취소도 같은 임계값/제한 기간을 사용한다. 호출 트랜잭션에 참여한다. */
    @Transactional
    public void recordPenalty(long userId) {
        if (!repository.lockStudent(userId)) throw BusinessException.notFound("학생 계정을 찾을 수 없습니다.");
        repository.increment(userId, policy.threshold(), LocalDateTime.now(clock).plusDays(policy.restrictionDays()));
    }
    /** 횟수만 초기화한다. 기존 예약 기록과 제한 종료 시각은 보존한다. */
    @Transactional
    public void resetCount(long userId) {
        if (!repository.lockStudent(userId)) throw BusinessException.notFound("학생 계정을 찾을 수 없습니다.");
        repository.reset(userId);
    }
}
