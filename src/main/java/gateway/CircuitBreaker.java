package gateway;

import java.util.function.LongSupplier;

/** Stops calling a broken provider for a while. CLOSED, OPEN, HALF_OPEN, then CLOSED again. */
public class CircuitBreaker {
    public enum State { CLOSED, OPEN, HALF_OPEN }

    private final int failureThreshold;
    private final long openMs;
    private final LongSupplier millisClock;
    private State state = State.CLOSED;
    private int failures;
    private long openedAt;

    public CircuitBreaker(int failureThreshold, long openMs, LongSupplier millisClock) {
        this.failureThreshold = failureThreshold;
        this.openMs = openMs;
        this.millisClock = millisClock;
    }

    public synchronized boolean allowRequest() {
        if (state == State.OPEN) {
            if (millisClock.getAsLong() - openedAt >= openMs) {
                state = State.HALF_OPEN; // let a trial call through
                return true;
            }
            return false;
        }
        return true;
    }

    public synchronized void onSuccess() {
        failures = 0;
        state = State.CLOSED;
    }

    public synchronized void onFailure() {
        failures++;
        if (state == State.HALF_OPEN || failures >= failureThreshold) {
            state = State.OPEN;
            openedAt = millisClock.getAsLong();
        }
    }

    public synchronized State state() { return state; }
}
