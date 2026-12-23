package gateway;

public interface Limiter {
    enum Result { ALLOWED, RATE_LIMITED, BUDGET_EXCEEDED }

    /** @param cost estimated AI tokens for this call. */
    Result tryAcquire(String key, long cost);
}
