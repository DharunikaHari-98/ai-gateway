# AI Gateway

A small Java 21 service that sits between your apps and AI models.
No frameworks. Only the JDK.

## What it does
```
client -> [auth] -> [rate limit + token budget] -> [cache] -> [router] -> provider 1
                                                                      \-> provider 2 (fallback)
                                     /metrics  (Prometheus text)   /health
```

| Part | File | Job |
|---|---|---|
| Rate limiter | `RateLimiter.java` | Bucket per API key, plus a total token budget |
| Cache | `ResponseCache.java` | LRU with time-to-live. Same question, saved answer |
| Circuit breaker | `CircuitBreaker.java` | Stops calling a broken provider for a while |
| Router | `Router.java` | Tries providers in order, skips broken ones |
| Providers | `HttpProvider.java`, `MockProvider.java` | Any OpenAI-style endpoint, or a fake model |
| Metrics | `Metrics.java` | Counters for requests, cache hits, failures, rejects |

## Run
```bash
bash ./build.sh                      # compile + 18 tests + jar
java -jar out/ai-gateway.jar    # listens on 127.0.0.1:8080

curl -XPOST localhost:8080/v1/complete \
  -H "X-API-Key: demo-key" -d '{"prompt":"What is Kubernetes?"}'
```

Use a real model:
```bash
PRIMARY_URL=https://api.openai.com/v1/chat/completions \
PRIMARY_KEY=... PRIMARY_MODEL=gpt-4o-mini java -jar out/ai-gateway.jar
```
If the primary fails, the mock model answers (fallback).

## Settings (environment)
`PORT`, `BIND_ADDRESS` (default 127.0.0.1), `API_KEYS` (comma list), `RATE_CAPACITY`,
`RATE_REFILL_PER_SEC`, `TOKEN_BUDGET`, `CACHE_MAX`, `CACHE_TTL_MS`.

## Deploy
- `Dockerfile`: multi-stage, runs as non-root.
- `k8s/deployment.yaml`: 2 replicas, health probes, limits. API keys come from a Secret.
- `.github/workflows/ci.yml`: builds and tests on every push.

## Redis (shared limits and cache)
Set `REDIS_ADDR=host:port`. Many gateway copies then share one bucket per key and one cache.
If Redis fails, each copy falls back to its own memory (counter: `gateway_redis_errors_total`).
```bash
redis-server --port 6390 &
REDIS_ADDR=127.0.0.1:6390 PORT=8081 java -jar out/ai-gateway.jar &
REDIS_ADDR=127.0.0.1:6390 PORT=8082 java -jar out/ai-gateway.jar &
```

## Measured results
Checked on a MacBook (Apple M4 Pro, 14 cores). Two gateway copies + local Redis + k6 on the same machine.
The model is the built-in mock, so real model delay is not included.

| Test | Result |
|---|---|
| Load: 50 users, 30 s (`loadtest/k6.js`) | 233,862 requests, about 7,790 req/s |
| Latency | avg 6.4 ms, p95 10.6 ms |
| Failed requests | 0 of 233,862 |
| Cache hits | about 80% (matches the 80% repeated questions in the test) |
| Shared limit: bucket of 10, 2 copies, 40 calls | exactly 10 allowed in total across both |
| Redis stopped mid-run | requests still answered (fallback) |

Run it yourself: `k6 run loadtest/k6.js`.

## Next steps
Real model in the test. Grafana dashboard. Live deployment link.
