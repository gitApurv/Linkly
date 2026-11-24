import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';

export const allowedCount = new Counter('linkly_ratelimit_allowed_307');
export const throttledCount = new Counter('linkly_ratelimit_throttled_429');
export const throttledLatency = new Trend('linkly_ratelimit_429_latency_ms', true);

export const options = {
    scenarios: {
        rate_limiting_burst: {
            executor: 'shared-iterations',
            vus: 20,
            iterations: 1250,
            maxDuration: '20s',
        },
    },
    thresholds: {
        // Throttled requests should be rejected virtually instantly (<5ms)
        'linkly_ratelimit_429_latency_ms': ['p(95)<5', 'p(99)<10'],
    },
};

const BASE_URL = __ENV.TARGET_URL || 'http://localhost:8080';
// Single fixed client IP to test sliding-window rate limit breach
const ATTACKER_IP = '198.51.100.99';

export default function () {
    const params = {
        redirects: 0,
        headers: {
            'X-Forwarded-For': ATTACKER_IP,
            'User-Agent': 'Mozilla/5.0 RateLimitTester/1.0',
        },
    };

    const res = http.get(`${BASE_URL}/promo-2026`, params);

    if (res.status === 307) {
        allowedCount.add(1);
    } else if (res.status === 429) {
        throttledCount.add(1);
        throttledLatency.add(res.timings.duration);
    }

    sleep(0.001);
}

export function handleSummary(data) {
    return {
        'tests/k6/results_scenario5.json': JSON.stringify(data, null, 2),
    };
}
