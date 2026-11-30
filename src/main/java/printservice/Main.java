package printservice;

import java.io.PrintStream;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Command-line entry point. Exit codes: 0 verified OK, 1 verification failed, 2 bad usage. */
public final class Main {

    public static final int EXIT_OK = 0;
    public static final int EXIT_VERIFY_FAILED = 1;
    public static final int EXIT_USAGE = 2;

    static final String USAGE = """
            Usage: java -jar target/bounded-print-queue.jar [options]

            Simulates P clients and C printers sharing one bounded FIFO print queue
            of capacity K, synchronized only with semaphores, then verifies that
            every job was printed exactly once.

            Options:
              --clients N      number of client threads P        (positive, default 4)
              --printers N     number of printer threads C       (positive, default 2)
              --capacity N     queue capacity K                  (positive, default 3)
              --jobs N         jobs per client J                 (0 or more, default 5)
              --produce-ms N   max random production delay, ms   (0..60000, default 50)
              --print-ms N     max random printing delay, ms     (0..60000, default 100)
              --seed N         seed for the random delays        (default 42)
              --trace          print timestamped events
              --help           show this help

            Options take a value as "--jobs 10" or "--jobs=10".
            Clients x jobs may be at most 10000000 in total.
            Exit codes: 0 = verified OK, 1 = verification failed, 2 = bad usage.
            """;

    /** Thrown for any command-line mistake; the message is shown to the user. */
    static final class UsageException extends Exception {
        private static final long serialVersionUID = 1L;

        UsageException(String message) {
            super(message);
        }
    }

    /** Parsed command line: either a help request or a config to run. */
    record Options(boolean help, SimulationConfig config) {
    }

    private Main() {
    }

    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err));
    }

    static int run(String[] args, PrintStream out, PrintStream err) {
        return run(args, out, err, PrintService.Hooks.NONE);
    }

    /** Same as {@link #run(String[], PrintStream, PrintStream)} with test hooks. */
    static int run(String[] args, PrintStream out, PrintStream err, PrintService.Hooks hooks) {
        Options options;
        try {
            options = parse(args);
        } catch (UsageException e) {
            err.println("error: " + e.getMessage());
            err.println();
            err.print(USAGE);
            return EXIT_USAGE;
        }
        if (options.help()) {
            out.print(USAGE);
            return EXIT_OK;
        }

        SimulationResult result;
        try {
            result = new PrintService(options.config(), out, hooks).run();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            err.println("error: interrupted while running the simulation");
            return EXIT_VERIFY_FAILED;
        }
        List<String> problems = result.verify();
        printSummary(result, problems, out);
        return problems.isEmpty() ? EXIT_OK : EXIT_VERIFY_FAILED;
    }

    static Options parse(String[] args) throws UsageException {
        int clients = 4;
        int printers = 2;
        int capacity = 3;
        int jobs = 5;
        int produceMs = 50;
        int printMs = 100;
        long seed = 42;
        boolean trace = false;
        boolean help = false;

        Set<String> seen = new HashSet<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (!arg.startsWith("--")) {
                throw new UsageException("unexpected argument '" + arg + "'");
            }
            String name = arg;
            String value = null;
            int eq = arg.indexOf('=');
            if (eq >= 0) {
                name = arg.substring(0, eq);
                value = arg.substring(eq + 1);
            }
            if (!seen.add(name)) {
                throw new UsageException(name + " was given more than once");
            }

            if (name.equals("--help") || name.equals("--trace")) {
                if (value != null) {
                    throw new UsageException(name + " does not take a value");
                }
                if (name.equals("--help")) {
                    help = true;
                } else {
                    trace = true;
                }
                continue;
            }
            if (!isValueOption(name)) {
                throw new UsageException("unknown option '" + name + "'");
            }
            if (value == null) {
                if (i + 1 >= args.length || args[i + 1].startsWith("--")) {
                    throw new UsageException(name + " needs a value");
                }
                value = args[++i];
            }
            switch (name) {
                case "--clients" -> clients = parseInt(name, value);
                case "--printers" -> printers = parseInt(name, value);
                case "--capacity" -> capacity = parseInt(name, value);
                case "--jobs" -> jobs = parseInt(name, value);
                case "--produce-ms" -> produceMs = parseInt(name, value);
                case "--print-ms" -> printMs = parseInt(name, value);
                case "--seed" -> seed = parseLong(name, value);
                default -> throw new UsageException("unknown option '" + name + "'");
            }
        }
        if (help) {
            return new Options(true, null);
        }
        try {
            return new Options(false,
                    new SimulationConfig(clients, printers, capacity, jobs, produceMs, printMs, seed, trace));
        } catch (IllegalArgumentException e) {
            throw new UsageException(e.getMessage());
        }
    }

    private static boolean isValueOption(String name) {
        return switch (name) {
            case "--clients", "--printers", "--capacity", "--jobs",
                 "--produce-ms", "--print-ms", "--seed" -> true;
            default -> false;
        };
    }

    private static int parseInt(String name, String value) throws UsageException {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new UsageException(name + " expects a whole number, got '" + value + "'");
        }
    }

    private static long parseLong(String name, String value) throws UsageException {
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            throw new UsageException(name + " expects a whole number, got '" + value + "'");
        }
    }

    static void printSummary(SimulationResult r, List<String> problems, PrintStream out) {
        SimulationConfig c = r.config();
        StringBuilder perPrinter = new StringBuilder();
        for (Map.Entry<String, Integer> e : r.perPrinterCounts().entrySet()) {
            if (perPrinter.length() > 0) {
                perPrinter.append("  ");
            }
            perPrinter.append(e.getKey()).append('=').append(e.getValue());
        }

        out.println();
        out.println("Bounded print queue simulation");
        out.printf(Locale.ROOT, "  clients P=%d  printers C=%d  capacity K=%d  jobs per client J=%d%n",
                c.clients(), c.printers(), c.capacity(), c.jobs());
        out.printf(Locale.ROOT, "  produce delay 0..%d ms  print delay 0..%d ms  seed %d%n",
                c.produceMs(), c.printMs(), c.seed());
        out.println("Results");
        out.printf(Locale.ROOT, "  jobs submitted        %d / %d%n", r.submitted(), c.totalJobs());
        out.printf(Locale.ROOT, "  jobs printed          %d%n", r.completedCount());
        out.printf(Locale.ROOT, "  max queue size        %d (capacity %d)%n", r.maxQueueSize(), c.capacity());
        out.printf(Locale.ROOT, "  max printing at once  %d of %d printers%n", r.maxConcurrentPrinting(), c.printers());
        out.printf(Locale.ROOT, "  per printer           %s%n", perPrinter);
        out.printf(Locale.ROOT, "  elapsed               %.1f ms%n", r.elapsedMillis());
        if (problems.isEmpty()) {
            out.println("VERIFIED OK: every job printed exactly once, FIFO order kept,"
                    + " queue never above K, queue empty at the end, no worker errors.");
        } else {
            out.println("VERIFICATION FAILED (" + problems.size() + " problem"
                    + (problems.size() == 1 ? "" : "s") + "):");
            for (String p : problems) {
                out.println("  - " + p);
            }
        }
    }
}
