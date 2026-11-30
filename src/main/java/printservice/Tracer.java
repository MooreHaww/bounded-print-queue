package printservice;

import java.io.PrintStream;
import java.util.Locale;
import java.util.concurrent.Semaphore;

/**
 * Prints timestamped events when enabled; does nothing otherwise.
 *
 * <p>A binary semaphore makes "read the clock + print the line" one step, so
 * timestamps in the output never go backwards. The queue calls
 * {@link #onPut}/{@link #onTake} while holding its own mutex, so the order
 * of acquisition is always queue mutex, then tracer mutex, never the reverse,
 * and no cycle (deadlock) can form.
 */
public final class Tracer implements QueueObserver {

    private final boolean enabled;
    private final PrintStream out;
    private final long startNanos;
    private final Semaphore mutex = new Semaphore(1, true);

    public Tracer(boolean enabled, PrintStream out) {
        this.enabled = enabled;
        this.out = out;
        this.startNanos = System.nanoTime();
    }

    public static Tracer disabled() {
        return new Tracer(false, System.out);
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** Prints {@code [   12.345 ms] who  message}. */
    public void event(String who, String message) {
        if (!enabled) {
            return;
        }
        mutex.acquireUninterruptibly();
        try {
            double ms = (System.nanoTime() - startNanos) / 1_000_000.0;
            out.println(String.format(Locale.ROOT, "[%9.3f ms] %-6s %s", ms, who, message));
        } finally {
            mutex.release();
        }
    }

    @Override
    public void onPut(PrintJob job, int sizeAfter, int capacity) {
        if (enabled) {
            event("queue", "+" + job.id() + "  size " + sizeAfter + "/" + capacity
                    + (sizeAfter == capacity ? "  FULL" : ""));
        }
    }

    @Override
    public void onTake(PrintJob job, int sizeAfter, int capacity) {
        if (enabled) {
            event("queue", "-" + job.id() + "  size " + sizeAfter + "/" + capacity
                    + (sizeAfter == 0 ? "  EMPTY" : ""));
        }
    }
}
