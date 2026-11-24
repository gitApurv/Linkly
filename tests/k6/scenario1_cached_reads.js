import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';

export const redirectLatency = new Trend('linkly_redirect_duration_ms', true);
export const errorRate = new Rate('linkly_error_rate');
export const redirectsCompleted = new Counter('linkly_redirects_completed');

export const options = {
    scenarios: {
        cached_reads_benchmark: {
            executor: 'ramping-vus',
            startVUs: 10,
            stages: [
                { duration: '5s', target: 50 },
                { duration: '15s', target: 100 },
                { duration: '5s', target: 0 },
            ],
            gracefulRampDown: '5s',
        },
    },
    thresholds: {
        'linkly_redirect_duration_ms': ['p(95)<15', 'p(99)<25'],
        'linkly_error_rate': ['rate<0.01'],
        'http_req_failed': ['rate<0.01'],
    },
};

const BASE_URL = __ENV.TARGET_URL || 'http://localhost:8080';
const HOT_SLUGS = ['promo-2026', 'summer-sale', 'launch-v1', 'fast-link', 'cloud-native'];

export default function () {
    const slug = HOT_SLUGS[Math.floor(Math.random() * HOT_SLUGS.length)];
    const ipOctet3 = (__VU % 150);
    const ipOctet4 = (__ITER % 250) + 1;
    const clientIp = `10.50.${ipOctet3}.${ipOctet4}`;

    const params = {
        redirects: 0,
        headers: {
            'X-Forwarded-For': clientIp,
            'User-Agent': 'Mozilla/5.0 LinklyBench/1.0',
            'Referer': 'https://twitter.com/promo',
        },
    };

    const res = http.get(`${BASE_URL}/${slug}`, params);
    redirectLatency.add(res.timings.duration);

    const success = check(res, {
        'status is 307': (r) => r.status === 307,
        'location header present': (r) => r.headers['Location'] !== undefined,
        'cache control is no-cache': (r) => r.headers['Cache-Control'] && r.headers['Cache-Control'].includes('no-cache'),
    });

    if (success) {
        redirectsCompleted.add(1);
        errorRate.add(0);
    } else {
        errorRate.add(1);
    }

    sleep(0.01); // 10ms pacing
}

export function handleSummary(data) {
    return {
        'tests/k6/results_scenario1.json': JSON.stringify(data, null, 2),
    };
}
