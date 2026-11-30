package printservice;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;

/**
 * Runs one simulation: starts C printers and P clients on one bounded queue,
 * waits for the clients, sends one stop job per printer, waits for the
 * printers, and collects the results.
 */
public final class PrintService {

    /**
     * Package-private fault-injection points, used only by tests to exercise
     * the error paths. {@code beforePut} runs in a client just before it puts
     * a job; {@code beforePrint} runs in a printer just before it prints one.
     */
    record Hooks(Consumer<PrintJob> beforePut, Consumer<PrintJob> beforePrint) {
        static final Hooks NONE = new Hooks(job -> { }, job -> { });
    }

    private final SimulationConfig config;
    private final PrintStream traceOut;
    private final Hooks hooks;

    public PrintService(SimulationConfig config) {
        this(config, System.out);
    }

    public PrintService(SimulationConfig config, PrintStream traceOut) {
        this(config, traceOut, Hooks.NONE);
    }

    PrintService(SimulationConfig config, PrintStream traceOut, Hooks hooks) {
        this.config = config;
        this.traceOut = traceOut;
        this.hooks = hooks;
    }

    public SimulationResult run() throws InterruptedException {
        Tracer tracer = new Tracer(config.trace(), traceOut);
        BoundedPrintQueue queue = new BoundedPrintQueue(config.capacity(), true, tracer);
        SharedStats stats = new SharedStats(config.printers());

        // Captures exceptions that escape a worker's run(), so they are reported, not lost.
        Thread.UncaughtExceptionHandler handler = (t, e) -> stats.recordError(t.getName(), e);

        List<Thread> printers = new ArrayList<>();
        for (int i = 1; i <= config.printers(); i++) {
            Printer p = new Printer(i, config.printMs(), randomFor(config.clients() + i), queue, stats, tracer,
                    hooks.beforePrint());
            printers.add(newThread(p, p.name(), handler));
        }
        List<Thread> clients = new ArrayList<>();
        for (int i = 1; i <= config.clients(); i++) {
            Client c = new Client(i, config.jobs(), config.produceMs(), randomFor(i), queue, stats, tracer,
                    hooks.beforePut());
            clients.add(newThread(c, c.name(), handler));
        }

        long start = System.nanoTime();
        printers.forEach(Thread::start);
        clients.forEach(Thread::start);

        for (Thread t : clients) {
            t.join();
        }
        tracer.event("main", "all clients done, sending " + config.printers() + " stop jobs");
        for (int i = 1; i <= config.printers(); i++) {
            queue.put(PrintJob.stop(i));
        }
        for (Thread t : printers) {
            t.join();
        }
        long elapsed = System.nanoTime() - start;
        tracer.event("main", "all printers stopped");

        return new SimulationResult(config, stats.submitted(), stats.completions(),
                queue.insertionLog(), queue.removalLog(), queue.maxObservedSize(), queue.size(),
                stats.errors(), queue.observerErrors(),
                stats.maxConcurrentPrinting(), stats.perPrinterCounts(), elapsed);
    }

    /** Each worker gets its own generator, so delays are reproducible for a given seed. */
    private Random randomFor(int workerIndex) {
        return new Random(config.seed() * 1_000_003L + workerIndex);
    }

    private static Thread newThread(Runnable r, String name, Thread.UncaughtExceptionHandler handler) {
        Thread t = new Thread(r, name);
        t.setUncaughtExceptionHandler(handler);
        return t;
    }
}
