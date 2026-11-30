package printservice;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Everything observed in one run, plus {@link #verify()} to check it. */
public final class SimulationResult {

    /** At most this many ids are listed per problem, to keep the report readable. */
    private static final int MAX_IDS_SHOWN = 10;

    private final SimulationConfig config;
    private final long submitted;
    private final List<SharedStats.Completion> completions;
    private final List<String> insertionLog;
    private final List<String> removalLog;
    private final int maxQueueSize;
    private final int finalQueueSize;
    private final List<String> errors;
    private final List<String> observerErrors;
    private final int maxConcurrentPrinting;
    private final Map<String, Integer> perPrinterCounts;
    private final long elapsedNanos;

    public SimulationResult(SimulationConfig config, long submitted,
                            List<SharedStats.Completion> completions,
                            List<String> insertionLog, List<String> removalLog,
                            int maxQueueSize, int finalQueueSize, List<String> errors,
                            List<String> observerErrors,
                            int maxConcurrentPrinting, Map<String, Integer> perPrinterCounts,
                            long elapsedNanos) {
        this.config = config;
        this.submitted = submitted;
        this.completions = List.copyOf(completions);
        this.insertionLog = List.copyOf(insertionLog);
        this.removalLog = List.copyOf(removalLog);
        this.maxQueueSize = maxQueueSize;
        this.finalQueueSize = finalQueueSize;
        this.errors = List.copyOf(errors);
        this.observerErrors = List.copyOf(observerErrors);
        this.maxConcurrentPrinting = maxConcurrentPrinting;
        this.perPrinterCounts = new LinkedHashMap<>(perPrinterCounts);
        this.elapsedNanos = elapsedNanos;
    }

    /**
     * Checks the run. An empty list means every check passed.
     * Checks: each expected job completed exactly once (none lost, duplicated
     * or unexpected); submitted count is P*J; removal order equals insertion
     * order (FIFO); max queue size is at most K; the queue ends empty; no
     * worker thread reported an error; the queue observer never threw.
     */
    public List<String> verify() {
        List<String> problems = new ArrayList<>();

        Set<String> expected = new LinkedHashSet<>();
        for (int c = 1; c <= config.clients(); c++) {
            for (int j = 1; j <= config.jobs(); j++) {
                expected.add(PrintJob.idFor(c, j));
            }
        }
        Map<String, Integer> timesCompleted = new LinkedHashMap<>();
        for (SharedStats.Completion done : completions) {
            timesCompleted.merge(done.jobId(), 1, Integer::sum);
        }

        List<String> missing = new ArrayList<>();
        for (String id : expected) {
            if (!timesCompleted.containsKey(id)) {
                missing.add(id);
            }
        }
        List<String> duplicated = new ArrayList<>();
        List<String> unexpected = new ArrayList<>();
        for (Map.Entry<String, Integer> e : timesCompleted.entrySet()) {
            if (!expected.contains(e.getKey())) {
                unexpected.add(e.getKey());
            } else if (e.getValue() > 1) {
                duplicated.add(e.getKey() + " x" + e.getValue());
            }
        }
        addIdProblem(problems, "lost jobs (never completed)", missing);
        addIdProblem(problems, "duplicated jobs (completed more than once)", duplicated);
        addIdProblem(problems, "unexpected jobs completed", unexpected);

        if (submitted != config.totalJobs()) {
            problems.add("submitted " + submitted + " jobs, expected " + config.totalJobs());
        }
        long expectedInsertions = config.totalJobs() + config.printers();
        if (insertionLog.size() != expectedInsertions) {
            problems.add("queue saw " + insertionLog.size() + " insertions, expected "
                    + expectedInsertions + " (jobs + stop jobs)");
        }
        if (!removalLog.equals(insertionLog)) {
            problems.add("FIFO violated: removal order differs from insertion order"
                    + firstDifference(insertionLog, removalLog));
        }
        if (maxQueueSize > config.capacity()) {
            problems.add("queue size reached " + maxQueueSize + ", above capacity " + config.capacity());
        }
        if (finalQueueSize != 0) {
            problems.add("queue not empty at the end: size " + finalQueueSize);
        }
        for (String error : errors) {
            problems.add("worker error: " + error);
        }
        for (String error : observerErrors) {
            problems.add("queue observer error: " + error);
        }
        return problems;
    }

    private static void addIdProblem(List<String> problems, String label, List<String> ids) {
        if (ids.isEmpty()) {
            return;
        }
        List<String> shown = ids.subList(0, Math.min(ids.size(), MAX_IDS_SHOWN));
        problems.add(ids.size() + " " + label + ": " + String.join(", ", shown)
                + (ids.size() > shown.size() ? ", ..." : ""));
    }

    private static String firstDifference(List<String> inserted, List<String> removed) {
        int n = Math.min(inserted.size(), removed.size());
        for (int i = 0; i < n; i++) {
            if (!inserted.get(i).equals(removed.get(i))) {
                return " (position " + i + ": inserted " + inserted.get(i) + ", removed " + removed.get(i) + ")";
            }
        }
        return " (inserted " + inserted.size() + ", removed " + removed.size() + ")";
    }

    public SimulationConfig config() {
        return config;
    }

    public long submitted() {
        return submitted;
    }

    public int completedCount() {
        return completions.size();
    }

    public List<SharedStats.Completion> completions() {
        return completions;
    }

    public List<String> insertionLog() {
        return insertionLog;
    }

    public List<String> removalLog() {
        return removalLog;
    }

    public int maxQueueSize() {
        return maxQueueSize;
    }

    public int finalQueueSize() {
        return finalQueueSize;
    }

    public List<String> errors() {
        return errors;
    }

    public List<String> observerErrors() {
        return observerErrors;
    }

    public int maxConcurrentPrinting() {
        return maxConcurrentPrinting;
    }

    public Map<String, Integer> perPrinterCounts() {
        return perPrinterCounts;
    }

    public long elapsedNanos() {
        return elapsedNanos;
    }

    public double elapsedMillis() {
        return elapsedNanos / 1_000_000.0;
    }
}
