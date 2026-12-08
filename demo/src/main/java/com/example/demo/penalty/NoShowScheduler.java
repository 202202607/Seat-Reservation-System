package com.example.demo.penalty;

import com.example.demo.policy.PolicyService;
import java.time.Clock;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.no-show.enabled", havingValue = "true", matchIfMissing = true)
public class NoShowScheduler {
    private static final Logger log = LoggerFactory.getLogger(NoShowScheduler.class);
    private final NoShowRepository repository;
    private final NoShowService service;
    private final NoShowProperties policy;
    private final PolicyService reservationPolicy;
    private final Clock clock;
    public NoShowScheduler(NoShowRepository repository, NoShowService service, NoShowProperties policy,
                           PolicyService reservationPolicy, Clock clock) {
        this.repository = repository; this.service = service; this.policy = policy;
        this.reservationPolicy = reservationPolicy; this.clock = clock;
    }
    @Scheduled(fixedDelayString = "${app.no-show.scan-interval:PT10M}")
    public void scan() {
        LocalDateTime cutoff = LocalDateTime.now(clock).minus(reservationPolicy.checkInWindow());
        long afterId = 0;
        while (true) {
            var candidates = repository.overdueAfter(cutoff, policy.batchSize(), afterId);
            if (candidates.isEmpty()) return;
            for (var candidate : candidates) {
                try { service.cancelOverdue(candidate); }
                catch (RuntimeException error) { log.error("노쇼 처리 실패 reservationId={}", candidate.id(), error); }
                afterId = candidate.id();
            }
            // 실패한 예약은 다음 주기에 다시 시도한다. ID 커서로 같은 실패 행의 무한 반복을 피한다.
            if (candidates.size() < policy.batchSize()) return;
        }
    }
}
