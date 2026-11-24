import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';

export const redirectLatency = new Trend('linkly_redirect_latency_ms', true);
export const creationLatency = new Trend('linkly_creation_latency_ms', true);
export const redirectsCount = new Counter('linkly_redirects_total');
export const creationsCount = new Counter('linkly_creations_total');
export const errorRate = new Rate('linkly_error_rate');

export const options = {
    scenarios: {
        mixed_traffic: {
            executor: 'ramping-vus',
            startVUs: 10,
            stages: [
                { duration: '5s', target: 40 },
                { duration: '15s', target: 80 },
                { duration: '5s', target: 0 },
            ],
            gracefulRampDown: '5s',
        },
    },
    thresholds: {
        'linkly_redirect_latency_ms': ['p(95)<80', 'p(99)<150'],
        'linkly_creation_latency_ms': ['p(95)<150', 'p(99)<300'],
        'linkly_error_rate': ['rate<0.02'],
        'http_req_failed': ['rate<0.02'],
    },
};

const BASE_URL = __ENV.TARGET_URL || 'http://localhost:8080';
const HOT_SLUGS = ['promo-2026', 'summer-sale', 'launch-v1', 'fast-link', 'cloud-native'];

export default function () {
    const isWrite = Math.random() < 0.10; // 90% Read, 10% Write
    const ipOctet3 = (__VU % 150);
    const ipOctet4 = (__ITER % 250) + 1;
    const clientIp = `172.16.${ipOctet3}.${ipOctet4}`;

    if (isWrite) {
        // WRITE PATH: Create short link
        const uniqueId = `${Date.now()}_${__VU}_${__ITER}`;
        const payload = JSON.stringify({
            originalUrl: `https://www.example.com/products/item_${uniqueId}?source=load_test`,
            customAlias: `item-${uniqueId.substring(uniqueId.length - 8)}`,
        });

        const params = {
            headers: {
                'Content-Type': 'application/json',
                'X-Forwarded-For': clientIp,
            },
        };

        const res = http.post(`${BASE_URL}/api/v1/links`, payload, params);
        creationLatency.add(res.timings.duration);

        const success = check(res, {
            'creation status is 201': (r) => r.status === 201,
            'has shortUrl': (r) => r.json('shortUrl') !== undefined,
        });

        if (success) {
            creationsCount.add(1);
            errorRate.add(0);
        } else {
            errorRate.add(1);
        }

    } else {
        // READ PATH: Redirect short URL
        const slug = HOT_SLUGS[Math.floor(Math.random() * HOT_SLUGS.length)];
        const params = {
            redirects: 0,
            headers: {
                'X-Forwarded-For': clientIp,
                'User-Agent': 'Mozilla/5.0 LinklyBench/1.0',
            },
        };

        const res = http.get(`${BASE_URL}/${slug}`, params);
        redirectLatency.add(res.timings.duration);

        const success = check(res, {
            'redirect status is 307': (r) => r.status === 307,
            'location header present': (r) => r.headers['Location'] !== undefined,
        });

        if (success) {
            redirectsCount.add(1);
            errorRate.add(0);
        } else {
            errorRate.add(1);
        }
    }

    sleep(0.01); // 10ms pacing
}

export function handleSummary(data) {
    return {
        'tests/k6/results_scenario2.json': JSON.stringify(data, null, 2),
    };
}
