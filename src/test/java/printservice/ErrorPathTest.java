package printservice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Injects failures through PrintService.Hooks and checks that they are reported, not swallowed. */
@Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class ErrorPathTest {

    private static final Consumer<PrintJob> NOTHING = job -> { };

    private static Consumer<PrintJob> failOn(String jobId) {
        return job -> {
            if (job.id().equals(jobId)) {
                throw new IllegalStateException("injected failure on " + jobId);
            }
        };
    }

    private static SimulationResult run(SimulationConfig config, PrintService.Hooks hooks) throws Exception {
        return new PrintService(config, System.out, hooks).run();
    }

    @Test
    void printerRecordsFailureAndKeepsPrinting() throws Exception {
        SimulationConfig config = new SimulationConfig(2, 2, 2, 5, 0, 0, 1, false);
        SimulationResult r = run(config, new PrintService.Hooks(NOTHING, failOn("C1-J3")));

        // The failing job is recorded; every other job is still printed and both printers stopped.
        assertEquals(1, r.errors().size(), r.errors().toString());
        assertTrue(r.errors().get(0).contains("printing C1-J3"), r.errors().toString());
        assertTrue(r.errors().get(0).contains("injected failure"), r.errors().toString());
        assertEquals(config.totalJobs() - 1, r.completedCount());
        assertEquals(0, r.finalQueueSize());

        List<String> problems = r.verify();
        assertTrue(problems.stream().anyMatch(p -> p.contains("lost") && p.contains("C1-J3")), problems.toString());
        assertTrue(problems.stream().anyMatch(p -> p.startsWith("worker error")), problems.toString());
    }

    @Test
    void uncaughtClientExceptionIsCapturedAndRunStillEnds() throws Exception {
        SimulationConfig config = new SimulationConfig(2, 2, 2, 5, 0, 0, 2, false);
        SimulationResult r = run(config, new PrintService.Hooks(failOn("C2-J2"), NOTHING));

        // C2's thread dies on an exception nobody catches; the handler records it.
        assertEquals(1, r.errors().size(), r.errors().toString());
        assertTrue(r.errors().get(0).startsWith("C2: "), r.errors().toString());
        assertTrue(r.errors().get(0).contains("injected failure on C2-J2"), r.errors().toString());
        assertEquals(6, r.submitted());          // C1: 5 jobs, C2: only C2-J1
        assertEquals(6, r.completedCount());
        assertEquals(0, r.finalQueueSize());     // stop jobs still sent and consumed

        List<String> problems = r.verify();
        assertTrue(problems.contains("submitted 6 jobs, expected 10"), problems.toString());
        assertTrue(problems.stream().anyMatch(p -> p.startsWith("4 lost jobs")), problems.toString());
        assertTrue(problems.stream().anyMatch(p -> p.startsWith("worker error: C2: ")), problems.toString());
    }

    @Test
    void mainExitsWithOneWhenVerificationFails() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        String[] args = {"--clients", "1", "--printers", "1", "--jobs", "2", "--produce-ms", "0", "--print-ms", "0"};

        int code = Main.run(args, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8),
                new PrintService.Hooks(NOTHING, failOn("C1-J1")));

        String text = out.toString(StandardCharsets.UTF_8);
        assertEquals(Main.EXIT_VERIFY_FAILED, code, text);
        assertTrue(text.contains("VERIFICATION FAILED"), text);
        assertTrue(text.contains("C1-J1"), text);
    }
}
