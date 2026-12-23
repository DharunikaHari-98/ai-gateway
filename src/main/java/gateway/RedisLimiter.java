package gateway;

import java.io.IOException;

/** Shared limiter. One Lua script runs inside Redis, so all gateway copies see the same bucket. */
public class RedisLimiter implements Limiter {
    private static final String LUA =
            "local t=redis.call('TIME') local now=tonumber(t[1])+tonumber(t[2])/1e6 "
          + "local d=redis.call('HMGET',KEYS[1],'tokens','ts','used') "
          + "local tokens=tonumber(d[1]) or tonumber(ARGV[1]) local ts=tonumber(d[2]) or now local used=tonumber(d[3]) or 0 "
          + "tokens=math.min(tonumber(ARGV[1]), tokens+(now-ts)*tonumber(ARGV[2])) "
          + "local cost=tonumber(ARGV[3]) local res=0 "
          + "if used+cost>tonumber(ARGV[4]) then res=2 elseif tokens<1 then res=1 else tokens=tokens-1 used=used+cost end "
          + "redis.call('HSET',KEYS[1],'tokens',tokens,'ts',now,'used',used) "
          + "return res";

    private final RedisClient redis;
    private final Limiter fallback;
    private final Metrics metrics;
    private final double capacity, refill;
    private final long budget;

    public RedisLimiter(RedisClient redis, double capacity, double refill, long budget, Limiter fallback, Metrics metrics) {
        this.redis = redis;
        this.capacity = capacity;
        this.refill = refill;
        this.budget = budget;
        this.fallback = fallback;
        this.metrics = metrics;
    }

    @Override
    public Result tryAcquire(String key, long cost) {
        try {
            Object r = redis.command("EVAL", LUA, "1", "rl:" + key,
                    String.valueOf(capacity), String.valueOf(refill), String.valueOf(cost), String.valueOf(budget));
            long v = (Long) r;
            return v == 0 ? Result.ALLOWED : v == 1 ? Result.RATE_LIMITED : Result.BUDGET_EXCEEDED;
        } catch (IOException | RuntimeException e) {
            metrics.inc("gateway_redis_errors_total");
            return fallback.tryAcquire(key, cost); // Redis down: use this copy's own limiter
        }
    }
}
