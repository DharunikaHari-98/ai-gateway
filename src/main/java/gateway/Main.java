package gateway;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;

public class Main {
    static String env(String k, String d) {
        String v = System.getenv(k);
        return v == null || v.isBlank() ? d : v;
    }

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(env("PORT", "8080"));
        // Local default is loopback. In a container, set BIND_ADDRESS=0.0.0.0.
        String bind = env("BIND_ADDRESS", "127.0.0.1");
        Set<String> apiKeys = Set.of(env("API_KEYS", "demo-key").split(","));
        Metrics metrics = new Metrics();

        double capacity = Double.parseDouble(env("RATE_CAPACITY", "10"));
        double refill = Double.parseDouble(env("RATE_REFILL_PER_SEC", "5"));
        long budget = Long.parseLong(env("TOKEN_BUDGET", "100000"));
        long ttlMs = Long.parseLong(env("CACHE_TTL_MS", "600000"));
        Limiter limiter = new RateLimiter(capacity, refill, budget, System::nanoTime);
        Cache cache = new ResponseCache(Integer.parseInt(env("CACHE_MAX", "1000")), ttlMs, System::currentTimeMillis);

        String redisAddr = env("REDIS_ADDR", ""); // host:port. Empty means no Redis.
        if (!redisAddr.isEmpty()) {
            String[] hp = redisAddr.split(":");
            RedisClient redis = new RedisClient(hp[0], Integer.parseInt(hp[1]), 16, 500);
            limiter = new RedisLimiter(redis, capacity, refill, budget, limiter, metrics);
            cache = new RedisCache(redis, ttlMs, cache, metrics);
            System.out.println("Using Redis at " + redisAddr);
        }

        List<Provider> providers = new ArrayList<>();
        String url = env("PRIMARY_URL", "");
        if (!url.isEmpty()) {
            providers.add(new HttpProvider("primary", url, env("PRIMARY_KEY", ""), env("PRIMARY_MODEL", "gpt-4o-mini")));
        }
        providers.add(new MockProvider("mock", false));
        Router router = new Router(providers, 3, 10_000, System::currentTimeMillis, metrics);

        HttpServer server = HttpServer.create(new InetSocketAddress(bind, port), 0);
        server.setExecutor(Executors.newFixedThreadPool(16));
        server.createContext("/health", ex -> send(ex, 200, "text/plain", "ok"));
        server.createContext("/metrics", ex -> send(ex, 200, "text/plain", metrics.render()));
        final Limiter fl = limiter;
        final Cache fc = cache;
        server.createContext("/v1/complete", ex -> handle(ex, apiKeys, fl, fc, router, metrics));
        server.start();
        System.out.println("AI Gateway listening on " + bind + ":" + port);
    }

    static void handle(HttpExchange ex, Set<String> apiKeys, Limiter limiter, Cache cache,
                       Router router, Metrics metrics) throws IOException {
        long start = System.nanoTime();
        metrics.inc("gateway_requests_total");
        try {
            if (!"POST".equals(ex.getRequestMethod())) {
                send(ex, 405, "application/json", err("use POST"));
                return;
            }
            String key = ex.getRequestHeaders().getFirst("X-API-Key");
            if (key == null || !apiKeys.contains(key)) {
                metrics.inc("gateway_unauthorized_total");
                send(ex, 401, "application/json", err("bad api key"));
                return;
            }
            String body = new String(ex.getRequestBody().readNBytes(64 * 1024), StandardCharsets.UTF_8);
            String prompt = Json.field(body, "prompt");
            if (prompt == null || prompt.isBlank() || prompt.length() > 8000) {
                send(ex, 400, "application/json", err("prompt required, max 8000 chars"));
                return;
            }
            long cost = Math.max(1, prompt.length() / 4); // rough: 4 chars is about 1 AI token
            Limiter.Result r = limiter.tryAcquire(key, cost);
            if (r != Limiter.Result.ALLOWED) {
                metrics.inc("gateway_rejected_total{reason=\"" + r + "\"}");
                ex.getResponseHeaders().add("Retry-After", "1");
                send(ex, 429, "application/json", err(r.name().toLowerCase()));
                return;
            }
            String ck = ResponseCache.keyFor(prompt);
            String hit = cache.get(ck);
            if (hit != null) {
                metrics.inc("gateway_cache_hit_total");
                send(ex, 200, "application/json", reply(hit, "cache", true));
                return;
            }
            metrics.inc("gateway_cache_miss_total");
            try {
                Router.Answer a = router.route(prompt);
                cache.put(ck, a.text());
                send(ex, 200, "application/json", reply(a.text(), a.provider(), false));
            } catch (IOException e) {
                send(ex, 502, "application/json", err("all providers failed"));
            }
        } finally {
            metrics.add("gateway_latency_ms_sum", (System.nanoTime() - start) / 1_000_000);
        }
    }

    static String reply(String answer, String provider, boolean cached) {
        return "{\"answer\":\"" + Json.escape(answer) + "\",\"provider\":\"" + provider + "\",\"cached\":" + cached + "}";
    }

    static String err(String m) { return "{\"error\":\"" + Json.escape(m) + "\"}"; }

    static void send(HttpExchange ex, int code, String type, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(code, b.length);
        ex.getResponseBody().write(b);
        ex.close();
    }
}
