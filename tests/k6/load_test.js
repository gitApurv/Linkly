import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';

// Custom Performance Metrics
export const redirectLatency = new Trend('linkly_redirect_duration_ms', true);
export const creationLatency = new Trend('linkly_creation_duration_ms', true);
export const errorRate = new Rate('linkly_error_rate');
export const redirectsCompleted = new Counter('linkly_redirects_completed');

export const options = {
    scenarios: {
        // High-concurrency redirection & link creation scenario
        high_throughput_load: {
            executor: 'ramping-vus',
            startVUs: 10,
            stages: [
                { duration: '30s', target: 500 },  // Warm-up
                { duration: '1m', target: 2000 },   // Peak load
                { duration: '30s', target: 0 },     // Cool-down
            ],
            gracefulRampDown: '10s',
        },
    },
    thresholds: {
        // Core SLA Targets: Sub-15ms p99 on redirection
        'linkly_redirect_duration_ms': ['p(95)<8', 'p(99)<15'],
        'linkly_error_rate': ['rate<0.01'], // Less than 1% errors
        'http_req_failed': ['rate<0.01'],
    },
};

const BASE_URL = __ENV.TARGET_URL || 'http://localhost:8080';

// Seed slugs to test cache hit ratios
const SEED_SLUGS = ['promo-2026', 'summer-sale', 'launch-v1', 'fast-link', 'test-slug'];

export default function () {
    const isWrite = Math.random() < 0.10; // 90% Read, 10% Write workload

    if (isWrite) {
        // WRITE PATH: Create a short link
        const payload = JSON.stringify({
            originalUrl: `https://www.example.com/campaign?t=${Date.now()}_${Math.random()}`,
            maxClicks: 1000,
        });

        const params = {
            headers: {
                'Content-Type': 'application/json',
            },
        };

        const res = http.post(`${BASE_URL}/api/v1/links`, payload, params);
        creationLatency.add(res.timings.duration);

        const success = check(res, {
            'creation status is 201': (r) => r.status === 201,
            'has shortUrl': (r) => r.json('shortUrl') !== undefined,
        });

        if (!success) {
            errorRate.add(1);
        } else {
            errorRate.add(0);
        }

    } else {
        // READ PATH: Redirect short URL
        const slug = SEED_SLUGS[Math.floor(Math.random() * SEED_SLUGS.length)];
        const params = {
            redirects: 0, // Do NOT follow redirects so we measure Linkly's 307 response latency directly
        };

        const res = http.get(`${BASE_URL}/${slug}`, params);
        redirectLatency.add(res.timings.duration);

        const success = check(res, {
            'redirect status is 307': (r) => r.status === 307,
            'location header present': (r) => r.headers['Location'] !== undefined,
            'cache-control is no-cache': (r) => r.headers['Cache-Control'] && r.headers['Cache-Control'].includes('no-cache'),
        });

        if (success) {
            redirectsCompleted.add(1);
            errorRate.add(0);
        } else if (res.status === 404 || res.status === 410) {
            // Expected for non-existent or expired links
            errorRate.add(0);
        } else {
            errorRate.add(1);
        }
    }

    sleep(0.01); // 10ms pacing between iterations
}
