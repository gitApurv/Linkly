import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';

export const rejectionLatency = new Trend('linkly_404_rejection_ms', true);
export const rejected404Count = new Counter('linkly_404_rejected_total');
export const unexpectedStatusRate = new Rate('linkly_unexpected_status_rate');

export const options = {
    scenarios: {
        cache_penetration_test: {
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
        'linkly_404_rejection_ms': ['p(95)<50', 'p(99)<100'],
        'linkly_unexpected_status_rate': ['rate<0.01'],
    },
};

const BASE_URL = __ENV.TARGET_URL || 'http://localhost:8080';

export default function () {
    const randomSlug = `missing-${Date.now()}-${__VU}-${__ITER}`;
    const ipOctet3 = (__VU % 150);
    const ipOctet4 = (__ITER % 250) + 1;
    const clientIp = `192.168.${ipOctet3}.${ipOctet4}`;

    const params = {
        redirects: 0,
        headers: {
            'X-Forwarded-For': clientIp,
            'User-Agent': 'Mozilla/5.0 PenetrationSimulator/1.0',
        },
    };

    const res = http.get(`${BASE_URL}/${randomSlug}`, params);
    rejectionLatency.add(res.timings.duration);

    const isExpected404 = check(res, {
        'status is 404 (Not Found)': (r) => r.status === 404,
        'response contains problem detail': (r) => r.json('detail') !== undefined,
    });

    if (isExpected404) {
        rejected404Count.add(1);
        unexpectedStatusRate.add(0);
    } else {
        unexpectedStatusRate.add(1);
    }

    sleep(0.01);
}

export function handleSummary(data) {
    return {
        'tests/k6/results_scenario3.json': JSON.stringify(data, null, 2),
    };
}
