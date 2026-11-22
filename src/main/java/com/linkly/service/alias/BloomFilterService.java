package com.linkly.service.alias;

import jakarta.annotation.PostConstruct;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class BloomFilterService {

    private static final Logger log = LoggerFactory.getLogger(BloomFilterService.class);
    private static final String BLOOM_FILTER_KEY = "linkly:bloom:custom_aliases";
    private static final long EXPECTED_INSERTIONS = 100_000_000L;
    private static final double FALSE_PROBABILITY = 0.001; // 0.1%

    private final RedissonClient redissonClient;
    private RBloomFilter<String> bloomFilter;

    public BloomFilterService(RedissonClient redissonClient) {
        this.redissonClient = redissonClient;
    }

    @PostConstruct
    public void init() {
        this.bloomFilter = redissonClient.getBloomFilter(BLOOM_FILTER_KEY);
        // tryInit only initializes if not already created
        boolean initialized = this.bloomFilter.tryInit(EXPECTED_INSERTIONS, FALSE_PROBABILITY);
        if (initialized) {
            log.info("Initialized Redisson Bloom Filter with {} expected elements and {} false probability",
                    EXPECTED_INSERTIONS, FALSE_PROBABILITY);
        }
    }

    /**
     * Checks if the alias might exist.
     * If false: The alias is GUARANTEED not to exist.
     * If true: The alias MIGHT exist (0.1% false positive rate).
     */
    public boolean mightContain(String alias) {
        if (bloomFilter == null) {
            init();
        }
        return bloomFilter.contains(alias);
    }

    /**
     * Adds a newly reserved custom alias to the Bloom filter.
     */
    public void add(String alias) {
        if (bloomFilter == null) {
            init();
        }
        bloomFilter.add(alias);
    }
}
