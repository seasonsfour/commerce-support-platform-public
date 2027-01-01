package com.portfolio.commerce.app.service;

import com.portfolio.commerce.app.repository.CustomerServiceMemoryRepository;
import com.portfolio.commerce.app.repository.CustomerServiceSessionRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@EnableScheduling
public class CustomerServiceRetentionJob {
    private final CustomerServiceMemoryRepository memories;
    private final CustomerServiceSessionRepository sessions;
    private final Clock clock;
    public CustomerServiceRetentionJob(CustomerServiceMemoryRepository memories,
                                      CustomerServiceSessionRepository sessions, Clock clock) {
        this.memories=memories; this.sessions=sessions; this.clock=clock;
    }
    @Scheduled(fixedDelayString="${customer-service.retention-cleanup-ms:3600000}", initialDelayString="${customer-service.retention-cleanup-ms:3600000}")
    @Transactional
    public void cleanup() {
        LocalDateTime now=LocalDateTime.now(clock);
        memories.deleteExpired(now);
        // Keep immutable ownership, but remove old conversation content and resume credentials.
        sessions.purgeOldContent(now.minusDays(30), now);
    }
}
