package gateway;

import java.io.IOException;
import java.util.List;
import java.util.function.LongSupplier;

/** Tries providers in order. Skips any whose breaker is open. */
public class Router {
    public record Answer(String text, String provider) {}

    private record Slot(Provider provider, CircuitBreaker breaker) {}

    private final List<Slot> slots;
    private final Metrics metrics;

    public Router(List<Provider> providers, int failureThreshold, long openMs, LongSupplier millisClock, Metrics metrics) {
        this.slots = providers.stream()
                .map(p -> new Slot(p, new CircuitBreaker(failureThreshold, openMs, millisClock)))
                .toList();
        this.metrics = metrics;
    }

    public Answer route(String prompt) throws IOException {
        IOException last = null;
        for (Slot s : slots) {
            String n = s.provider().name();
            if (!s.breaker().allowRequest()) {
                metrics.inc("gateway_breaker_skipped_total{provider=\"" + n + "\"}");
                continue;
            }
            try {
                String text = s.provider().complete(prompt);
                s.breaker().onSuccess();
                metrics.inc("gateway_provider_success_total{provider=\"" + n + "\"}");
                return new Answer(text, n);
            } catch (IOException e) {
                s.breaker().onFailure();
                metrics.inc("gateway_provider_failure_total{provider=\"" + n + "\"}");
                last = e;
            }
        }
        throw last != null ? last : new IOException("all providers unavailable");
    }
}
