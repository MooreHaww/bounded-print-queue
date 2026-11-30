package printservice;

import java.util.Random;

/**
 * A producer: creates {@code jobs} print jobs, each after a random
 * production delay spent outside the queue, and puts them into the queue.
 */
public final class Client implements Runnable {

    private final int number;
    private final int jobs;
    private final int produceMs;
    private final Random random;
    private final BoundedPrintQueue queue;
    private final SharedStats stats;
    private final Tracer tracer;

    public Client(int number, int jobs, int produceMs, Random random,
                  BoundedPrintQueue queue, SharedStats stats, Tracer tracer) {
        this.number = number;
        this.jobs = jobs;
        this.produceMs = produceMs;
        this.random = random;
        this.queue = queue;
        this.stats = stats;
        this.tracer = tracer;
    }

    public String name() {
        return "C" + number;
    }

    @Override
    public void run() {
        try {
            for (int seq = 1; seq <= jobs; seq++) {
                Delays.sleepUpTo(produceMs, random);          // produce, outside the queue
                PrintJob job = PrintJob.of(number, seq);
                tracer.event(name(), "waiting to put " + job.id());
                queue.put(job);
                tracer.event(name(), "put " + job.id() + " done");
                stats.recordSubmitted();
            }
            tracer.event(name(), "finished");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            stats.recordError(name(), e);
        }
    }
}
