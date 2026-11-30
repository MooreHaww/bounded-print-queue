package printservice;

/**
 * Parameters of one simulation run.
 *
 * @param clients   number of client (producer) threads, P &gt; 0
 * @param printers  number of printer (consumer) threads, C &gt; 0
 * @param capacity  queue capacity, K &gt; 0
 * @param jobs      jobs per client, J &gt;= 0
 * @param produceMs max random production delay per job in ms (0..value)
 * @param printMs   max random printing delay per job in ms (0..value)
 * @param seed      seed for the per-thread random delay generators
 * @param trace     print timestamped events
 */
public record SimulationConfig(
        int clients, int printers, int capacity, int jobs,
        int produceMs, int printMs, long seed, boolean trace) {

    /** Upper bound for the delay options, so a typo cannot hang a run for days. */
    public static final int MAX_DELAY_MS = 60_000;

    public SimulationConfig {
        requirePositive("clients", clients);
        requirePositive("printers", printers);
        requirePositive("capacity", capacity);
        if (jobs < 0) {
            throw new IllegalArgumentException("jobs must be >= 0, was " + jobs);
        }
        requireDelay("produce-ms", produceMs);
        requireDelay("print-ms", printMs);
    }

    /** Total number of ordinary jobs the clients will submit (P * J). */
    public long totalJobs() {
        return (long) clients * jobs;
    }

    private static void requirePositive(String name, int value) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be positive, was " + value);
        }
    }

    private static void requireDelay(String name, int value) {
        if (value < 0 || value > MAX_DELAY_MS) {
            throw new IllegalArgumentException(
                    name + " must be between 0 and " + MAX_DELAY_MS + ", was " + value);
        }
    }
}
