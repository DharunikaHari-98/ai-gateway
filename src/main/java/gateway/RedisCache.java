package gateway;

import java.io.IOException;

/** Shared cache in Redis. If Redis fails, falls back to this copy's own cache. */
public class RedisCache implements Cache {
    private final RedisClient redis;
    private final Cache fallback;
    private final Metrics metrics;
    private final long ttlMs;

    public RedisCache(RedisClient redis, long ttlMs, Cache fallback, Metrics metrics) {
        this.redis = redis;
        this.ttlMs = ttlMs;
        this.fallback = fallback;
        this.metrics = metrics;
    }

    @Override
    public String get(String key) {
        try {
            return (String) redis.command("GET", "rc:" + key);
        } catch (IOException | RuntimeException e) {
            metrics.inc("gateway_redis_errors_total");
            return fallback.get(key);
        }
    }

    @Override
    public void put(String key, String value) {
        try {
            redis.command("SET", "rc:" + key, value, "PX", String.valueOf(ttlMs));
        } catch (IOException | RuntimeException e) {
            metrics.inc("gateway_redis_errors_total");
            fallback.put(key, value);
        }
    }
}
