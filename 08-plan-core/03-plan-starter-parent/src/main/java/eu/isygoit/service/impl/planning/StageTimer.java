package eu.isygoit.service.impl.planning;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;

/**
 * Collects elapsed wall time by planning-pipeline stage for one solve.
 */
public final class StageTimer {
    public static final StageTimer NOOP = new StageTimer(false);

    private final boolean enabled;
    private final ConcurrentHashMap<String, LongAdder> elapsedNanos = new ConcurrentHashMap<>();

    public StageTimer() {
        this(true);
    }

    private StageTimer(boolean enabled) {
        this.enabled = enabled;
    }

    /**
     * Starts timing a stage. Closing the returned scope records its elapsed duration.
     */
    public Scope start(String stage) {
        if (stage == null || stage.isBlank()) {
            throw new IllegalArgumentException("Stage name must not be blank");
        }
        return new Scope(this, stage, enabled ? System.nanoTime() : 0L);
    }

    /**
     * Adds a previously measured duration to a stage.
     */
    public void recordNanos(String stage, long nanos) {
        if (!enabled) {
            return;
        }
        if (stage == null || stage.isBlank() || nanos < 0) {
            throw new IllegalArgumentException("Stage name must be non-blank and duration non-negative");
        }
        elapsedNanos.computeIfAbsent(stage, ignored -> new LongAdder()).add(nanos);
    }

    /**
     * Returns an immutable, key-sorted snapshot in milliseconds.
     */
    public Map<String, Long> snapshotMillis() {
        if (!enabled || elapsedNanos.isEmpty()) {
            return Map.of();
        }
        Map<String, Long> snapshot = new TreeMap<>();
        elapsedNanos.forEach((stage, elapsed) ->
                snapshot.put(stage, TimeUnit.NANOSECONDS.toMillis(elapsed.sum())));
        return Collections.unmodifiableMap(snapshot);
    }

    public static final class Scope implements AutoCloseable {
        private final StageTimer timer;
        private final String stage;
        private final long startedNanos;
        private boolean closed;

        private Scope(StageTimer timer, String stage, long startedNanos) {
            this.timer = timer;
            this.stage = stage;
            this.startedNanos = startedNanos;
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                if (timer.enabled) {
                    timer.recordNanos(stage, Math.max(0L, System.nanoTime() - startedNanos));
                }
            }
        }
    }
}
