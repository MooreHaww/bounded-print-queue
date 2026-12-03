package printservice;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;

/**
 * Statistics shared by all worker threads. Every field is read and written
 * only while holding {@code mutex}, a binary semaphore. None of these
 * methods block on anything else while holding it.
 */
public final class SharedStats {

    /** One finished print: which job, on which printer. */
    public record Completion(String jobId, String printer) {
    }

    private final Semaphore mutex = new Semaphore(1);   // non-fair: order of bookkeeping does not matter

    private final List<Completion> completions = new ArrayList<>();
    private final int[] perPrinter;               // index 0 is printer P1
    private final List<String> errors = new ArrayList<>();
    private long submitted;
    private int currentPrinting;
    private int maxConcurrentPrinting;

    public SharedStats(int printers) {
        this.perPrinter = new int[printers];
    }

    /** A client finished a put. */
    public void recordSubmitted() {
        mutex.acquireUninterruptibly();
        try {
            submitted++;
        } finally {
            mutex.release();
        }
    }

    /** A printer starts printing; tracks the peak number printing at once. */
    public void beginPrint() {
        mutex.acquireUninterruptibly();
        try {
            currentPrinting++;
            if (currentPrinting > maxConcurrentPrinting) {
                maxConcurrentPrinting = currentPrinting;
            }
        } finally {
            mutex.release();
        }
    }

    /** A printer finished printing {@code job}. {@code printerNumber} starts at 1. */
    public void endPrint(PrintJob job, int printerNumber) {
        mutex.acquireUninterruptibly();
        try {
            currentPrinting--;
            completions.add(new Completion(job.id(), "P" + printerNumber));
            perPrinter[printerNumber - 1]++;
        } finally {
            mutex.release();
        }
    }

    /** A printer gave up on a job without completing it (exception while printing). */
    public void abortPrint() {
        mutex.acquireUninterruptibly();
        try {
            currentPrinting--;
        } finally {
            mutex.release();
        }
    }

    public void recordError(String threadName, Throwable error) {
        mutex.acquireUninterruptibly();
        try {
            errors.add(threadName + ": " + error);
        } finally {
            mutex.release();
        }
    }

    public long submitted() {
        mutex.acquireUninterruptibly();
        try {
            return submitted;
        } finally {
            mutex.release();
        }
    }

    public int maxConcurrentPrinting() {
        mutex.acquireUninterruptibly();
        try {
            return maxConcurrentPrinting;
        } finally {
            mutex.release();
        }
    }

    public List<Completion> completions() {
        mutex.acquireUninterruptibly();
        try {
            return List.copyOf(completions);
        } finally {
            mutex.release();
        }
    }

    public List<String> errors() {
        mutex.acquireUninterruptibly();
        try {
            return List.copyOf(errors);
        } finally {
            mutex.release();
        }
    }

    /** Completed jobs per printer, in order P1..PC. */
    public Map<String, Integer> perPrinterCounts() {
        mutex.acquireUninterruptibly();
        try {
            Map<String, Integer> result = new LinkedHashMap<>();
            for (int i = 0; i < perPrinter.length; i++) {
                result.put("P" + (i + 1), perPrinter[i]);
            }
            return result;
        } finally {
            mutex.release();
        }
    }
}
