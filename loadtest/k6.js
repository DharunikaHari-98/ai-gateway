import http from 'k6/http';
import { check } from 'k6';

// Two gateway copies share one Redis. Traffic is split between them.
const TARGETS = (__ENV.TARGETS || 'http://127.0.0.1:18081,http://127.0.0.1:18082').split(',');

export const options = {
  scenarios: {
    steady: { executor: 'constant-vus', vus: Number(__ENV.VUS || 50), duration: __ENV.DURATION || '30s' },
  },
  thresholds: { http_req_failed: ['rate<0.01'], http_req_duration: ['p(95)<100'] },
};

export default function () {
  // 80% repeated questions (cache hits), 20% new questions (cache misses).
  const repeated = Math.random() < 0.8;
  const prompt = repeated ? 'common question ' + Math.floor(Math.random() * 20)
                          : 'new question ' + Math.random();
  const base = TARGETS[Math.floor(Math.random() * TARGETS.length)];
  const res = http.post(base + '/v1/complete', JSON.stringify({ prompt }),
    { headers: { 'X-API-Key': 'demo-key', 'Content-Type': 'application/json' } });
  check(res, { 'status 200': (r) => r.status === 200 });
}
