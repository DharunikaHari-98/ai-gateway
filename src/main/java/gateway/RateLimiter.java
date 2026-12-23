package gateway;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/** Bucket limiter per API key, plus a total AI-token budget per key. */
public class RateLimiter implements Limiter {
    private static final class Bucket {
        double tokens;
        long lastNanos;
        long used;
    }

    private final double capacity;
    private final double refillPerSec;
    private final long budget;
    private final LongSupplier nanoClock;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    public RateLimiter(double capacity, double refillPerSec, long budget, LongSupplier nanoClock) {
        this.capacity = capacity;
        this.refillPerSec = refillPerSec;
        this.budget = budget;
        this.nanoClock = nanoClock;
    }

    @Override
    public Result tryAcquire(String key, long cost) {
        Bucket b = buckets.computeIfAbsent(key, k -> {
            Bucket nb = new Bucket();
            nb.tokens = capacity;
            nb.lastNanos = nanoClock.getAsLong();
            return nb;
        });
        synchronized (b) {
            long now = nanoClock.getAsLong();
            double elapsedSec = (now - b.lastNanos) / 1_000_000_000.0;
            b.tokens = Math.min(capacity, b.tokens + elapsedSec * refillPerSec);
            b.lastNanos = now;
            if (b.used + cost > budget) return Result.BUDGET_EXCEEDED;
            if (b.tokens < 1) return Result.RATE_LIMITED;
            b.tokens -= 1;
            b.used += cost;
            return Result.ALLOWED;
        }
    }
}
