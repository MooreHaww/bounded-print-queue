package printservice;

import java.util.Random;
import java.util.function.Consumer;

/**
 * A consumer: takes jobs from the queue and prints them, until it takes a
 * stop job. Printing happens outside the queue, so several printers can
 * print at the same time.
 */
public final class Printer implements Runnable {

    private final int number;
    private final int printMs;
    private final Random random;
    private final BoundedPrintQueue queue;
    private final SharedStats stats;
    private final Tracer tracer;
    private final Consumer<PrintJob> beforePrint;   // test hook, no-op by default

    public Printer(int number, int printMs, Random random,
                   BoundedPrintQueue queue, SharedStats stats, Tracer tracer) {
        this(number, printMs, random, queue, stats, tracer, job -> { });
    }

    Printer(int number, int printMs, Random random,
            BoundedPrintQueue queue, SharedStats stats, Tracer tracer, Consumer<PrintJob> beforePrint) {
        this.number = number;
        this.beforePrint = beforePrint;
        this.printMs = printMs;
        this.random = random;
        this.queue = queue;
        this.stats = stats;
        this.tracer = tracer;
    }

    public String name() {
        return "P" + number;
    }

    @Override
    public void run() {
        try {
            while (true) {
                if (tracer.isEnabled()) {
                    tracer.event(name(), "waiting to take");
                }
                PrintJob job = queue.take();
                if (tracer.isEnabled()) {
                    tracer.event(name(), "take done -> " + job.id());
                }
                if (job.isStop()) {
                    if (tracer.isEnabled()) {
                        tracer.event(name(), "stopping");
                    }
                    return;
                }
                print(job);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            stats.recordError(name(), e);
        }
    }

    /**
     * Prints one job. A RuntimeException here is recorded and the printer keeps
     * going, so it still consumes its stop job and the driver cannot get stuck
     * putting stop jobs into a queue nobody empties.
     */
    private void print(PrintJob job) throws InterruptedException {
        stats.beginPrint();
        boolean done = false;
        try {
            beforePrint.accept(job);
            Delays.sleepUpTo(printMs, random);              // print, outside the queue
            stats.endPrint(job, number);
            done = true;
            if (tracer.isEnabled()) {
                tracer.event(name(), "printed " + job.id());
            }
        } catch (RuntimeException e) {
            stats.recordError(name() + " printing " + job.id(), e);
        } finally {
            if (!done) {
                stats.abortPrint();
            }
        }
    }
}
