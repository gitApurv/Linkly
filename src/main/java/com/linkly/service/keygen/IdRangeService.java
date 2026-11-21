package com.linkly.service.keygen;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class IdRangeService {

    private static final Logger log = LoggerFactory.getLogger(IdRangeService.class);
    private static final String SEQUENCE_KEY = "linkly:global:id_sequence";

    private final StringRedisTemplate redisTemplate;
    private final long chunkSize;
    private final long prefetchThreshold;

    private final AtomicLong currentId = new AtomicLong(0);
    private final AtomicLong currentEnd = new AtomicLong(0);

    private final AtomicLong nextStart = new AtomicLong(0);
    private final AtomicLong nextEnd = new AtomicLong(0);
    private final AtomicBoolean isPrefetching = new AtomicBoolean(false);

    public IdRangeService(StringRedisTemplate redisTemplate,
                          @Value("${linkly.id-lease-chunk-size:1000000}") long chunkSize) {
        this.redisTemplate = redisTemplate;
        this.chunkSize = chunkSize;
        this.prefetchThreshold = Math.max(10, chunkSize / 10);
    }

    /**
     * Atomically dispenses the next monotonic 64-bit ID.
     */
    public long getNextId() {
        while (true) {
            long current = currentId.incrementAndGet();
            long max = currentEnd.get();

            if (current <= max) {
                // Check if we need to pre-fetch next range in background
                if (max - current <= prefetchThreshold && nextEnd.get() == 0 && isPrefetching.compareAndSet(false, true)) {
                    Thread.ofVirtual().start(this::prefetchNextRange);
                }
                return current;
            }

            // Current block exhausted: switch to next pre-fetched block or fetch synchronously
            synchronized (this) {
                if (currentId.get() > currentEnd.get()) {
                    if (nextEnd.get() > 0) {
                        currentId.set(nextStart.get() - 1);
                        currentEnd.set(nextEnd.get());
                        nextStart.set(0);
                        nextEnd.set(0);
                        isPrefetching.set(false);
                    } else {
                        allocateNewRange();
                    }
                }
            }
        }
    }

    private void prefetchNextRange() {
        try {
            Long newEnd = redisTemplate.opsForValue().increment(SEQUENCE_KEY, chunkSize);
            if (newEnd != null) {
                long start = newEnd - chunkSize + 1;
                nextStart.set(start);
                nextEnd.set(newEnd);
                log.info("Prefetched next ID range: [{} - {}]", start, newEnd);
            }
        } catch (Exception e) {
            log.error("Failed to prefetch next ID range from Redis", e);
            isPrefetching.set(false);
        }
    }

    private void allocateNewRange() {
        Long newEnd = redisTemplate.opsForValue().increment(SEQUENCE_KEY, chunkSize);
        if (newEnd == null) {
            throw new IllegalStateException("Failed to lease ID range from Redis: null response");
        }
        long start = newEnd - chunkSize + 1;
        currentId.set(start - 1);
        currentEnd.set(newEnd);
        log.info("Allocated new primary ID range: [{} - {}]", start, newEnd);
    }
}
