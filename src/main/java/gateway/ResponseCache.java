package gateway;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/** LRU cache with a time-to-live. Same question gives the saved answer. */
public class ResponseCache implements Cache {
    private record Entry(String value, long expiresAtMs) {}

    private final long ttlMs;
    private final LongSupplier millisClock;
    private final Map<String, Entry> map;

    public ResponseCache(int maxEntries, long ttlMs, LongSupplier millisClock) {
        this.ttlMs = ttlMs;
        this.millisClock = millisClock;
        this.map = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Entry> eldest) {
                return size() > maxEntries;
            }
        };
    }

    public static String keyFor(String prompt) {
        String normalized = prompt.trim().toLowerCase().replaceAll("\\s+", " ");
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(normalized.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte x : d) sb.append(String.format("%02x", x));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public synchronized String get(String key) {
        Entry e = map.get(key);
        if (e == null) return null;
        if (e.expiresAtMs() <= millisClock.getAsLong()) {
            map.remove(key);
            return null;
        }
        return e.value();
    }

    @Override
    public synchronized void put(String key, String value) {
        map.put(key, new Entry(value, millisClock.getAsLong() + ttlMs));
    }

    public synchronized int size() { return map.size(); }
}
