package gateway;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Counters printed in Prometheus text format. */
public class Metrics {
    private final Map<String, AtomicLong> counters = new ConcurrentHashMap<>();

    public void inc(String name) { add(name, 1); }

    public void add(String name, long n) {
        counters.computeIfAbsent(name, k -> new AtomicLong()).addAndGet(n);
    }

    public long get(String name) {
        AtomicLong v = counters.get(name);
        return v == null ? 0 : v.get();
    }

    public String render() {
        StringBuilder sb = new StringBuilder();
        new TreeMap<>(counters).forEach((k, v) -> sb.append(k).append(' ').append(v.get()).append('\n'));
        return sb.toString();
    }
}
