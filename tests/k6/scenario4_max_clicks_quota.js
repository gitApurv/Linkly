import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';

export const redirect307Count = new Counter('linkly_quota_redirects_307');
export const capped410Count = new Counter('linkly_quota_capped_410');
export const quotaLatency = new Trend('linkly_quota_latency_ms', true);
export const anomalyRate = new Rate('linkly_quota_anomaly_rate');

export const options = {
    scenarios: {
        quota_concurrency_storm: {
            executor: 'shared-iterations',
            vus: 50,
            iterations: 1200,
            maxDuration: '30s',
        },
    },
    thresholds: {
        'linkly_quota_anomaly_rate': ['rate<0.001'], // 0% unexpected status codes
        'linkly_quota_latency_ms': ['p(95)<10', 'p(99)<20'],
    },
};

const BASE_URL = __ENV.TARGET_URL || 'http://localhost:8080';
const TARGET_SLUG = 'flash-sale-500';

export default function () {
    const ipOctet3 = (__VU % 200);
    const ipOctet4 = (__ITER % 250) + 1;
    const clientIp = `10.80.${ipOctet3}.${ipOctet4}`;

    const params = {
        redirects: 0,
        headers: {
            'X-Forwarded-For': clientIp,
            'User-Agent': 'Mozilla/5.0 QuotaRacer/1.0',
        },
    };

    const res = http.get(`${BASE_URL}/${TARGET_SLUG}`, params);
    quotaLatency.add(res.timings.duration);

    if (res.status === 307) {
        redirect307Count.add(1);
        anomalyRate.add(0);
    } else if (res.status === 410) {
        capped410Count.add(1);
        anomalyRate.add(0);
    } else {
        anomalyRate.add(1); // Unexpected error
    }

    sleep(0.002);
}

export function handleSummary(data) {
    return {
        'tests/k6/results_scenario4.json': JSON.stringify(data, null, 2),
    };
}
