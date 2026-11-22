package com.linkly.scheduler;

import com.linkly.repository.LinkRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.concurrent.TimeUnit;

@Component
public class ExpirationCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(ExpirationCleanupScheduler.class);
    private static final int BATCH_SIZE = 5000;

    private final LinkRepository linkRepository;

    public ExpirationCleanupScheduler(LinkRepository linkRepository) {
        this.linkRepository = linkRepository;
    }

    /**
     * Tier 2: Active Scheduled Database Purge
     * Runs every 15 minutes to soft-delete expired or capped links in PostgreSQL using SKIP LOCKED.
     */
    @Scheduled(fixedRate = 15, timeUnit = TimeUnit.MINUTES)
    @Transactional
    public void purgeExpiredLinks() {
        try {
            int updated = linkRepository.expireLinksBatch(BATCH_SIZE);
            if (updated > 0) {
                log.info("Expiration cleanup worker soft-deleted {} expired/capped links", updated);
            }
        } catch (Exception e) {
            log.error("Error during scheduled link expiration batch cleanup", e);
        }
    }
}
