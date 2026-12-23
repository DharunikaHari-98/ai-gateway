package gateway;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/** Plain test runner. No test library needed. Exit code 1 if any test fails. */
public class AllTests {
    static int failed = 0, passed = 0;

    static void check(String name, boolean ok) {
        if (ok) { passed++; System.out.println("PASS " + name); }
        else { failed++; System.out.println("FAIL " + name); }
    }

    public static void main(String[] args) {
        rateLimiter();
        cache();
        breaker();
        router();
        json();
        System.out.println(passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    static void rateLimiter() {
        AtomicLong nanos = new AtomicLong();
        RateLimiter rl = new RateLimiter(2, 1, 100, nanos::get);
        check("limiter allows up to capacity",
                rl.tryAcquire("a", 1) == Limiter.Result.ALLOWED && rl.tryAcquire("a", 1) == Limiter.Result.ALLOWED);
        check("limiter blocks when empty", rl.tryAcquire("a", 1) == Limiter.Result.RATE_LIMITED);
        check("limiter keys are separate", rl.tryAcquire("b", 1) == Limiter.Result.ALLOWED);
        nanos.addAndGet(1_000_000_000L);
        check("limiter refills over time", rl.tryAcquire("a", 1) == Limiter.Result.ALLOWED);
        RateLimiter small = new RateLimiter(100, 100, 10, nanos::get);
        check("budget blocks big cost", small.tryAcquire("a", 11) == Limiter.Result.BUDGET_EXCEEDED);
    }

    static void cache() {
        AtomicLong ms = new AtomicLong();
        ResponseCache c = new ResponseCache(2, 1000, ms::get);
        c.put("a", "1");
        check("cache hit", "1".equals(c.get("a")));
        ms.addAndGet(1000);
        check("cache expires", c.get("a") == null);
        c.put("x", "1"); c.put("y", "2"); c.get("x"); c.put("z", "3");
        check("cache evicts least recent", c.get("y") == null && c.get("x") != null);
        check("cache key ignores case and spaces",
                ResponseCache.keyFor("Hello  World").equals(ResponseCache.keyFor(" hello world ")));
    }

    static void breaker() {
        AtomicLong ms = new AtomicLong();
        CircuitBreaker cb = new CircuitBreaker(2, 100, ms::get);
        cb.onFailure(); cb.onFailure();
        check("breaker opens after failures", cb.state() == CircuitBreaker.State.OPEN && !cb.allowRequest());
        ms.addAndGet(100);
        check("breaker half-opens after wait", cb.allowRequest() && cb.state() == CircuitBreaker.State.HALF_OPEN);
        cb.onSuccess();
        check("breaker closes on success", cb.state() == CircuitBreaker.State.CLOSED);
    }

    static void router() {
        AtomicLong ms = new AtomicLong();
        Metrics m = new Metrics();
        MockProvider bad = new MockProvider("bad", true);
        MockProvider good = new MockProvider("good", false);
        Router r = new Router(List.of(bad, good), 2, 1000, ms::get, m);
        try {
            check("router falls back to second provider", r.route("hi").provider().equals("good"));
            r.route("hi");
            r.route("hi");
            check("router skips open breaker", m.get("gateway_breaker_skipped_total{provider=\"bad\"}") >= 1);
        } catch (IOException e) {
            check("router no exception", false);
        }
        Router none = new Router(List.of(new MockProvider("x", true)), 2, 1000, ms::get, m);
        try { none.route("hi"); check("router throws if all fail", false); }
        catch (IOException e) { check("router throws if all fail", true); }
    }

    static void json() {
        String s = "{\"prompt\": \"line1\\nsay \\\"hi\\\"\"}";
        check("json reads escapes", "line1\nsay \"hi\"".equals(Json.field(s, "prompt")));
        check("json escape round trip", "a\\\"b".equals(Json.escape("a\"b")));
        check("json missing field is null", Json.field(s, "nope") == null);
    }
}
