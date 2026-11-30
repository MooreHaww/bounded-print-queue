package printservice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class MainArgsTest {

    private static Main.Options parse(String... args) throws Main.UsageException {
        return Main.parse(args);
    }

    @Test
    void defaults() throws Exception {
        SimulationConfig c = parse().config();
        assertEquals(new SimulationConfig(4, 2, 3, 5, 50, 100, 42, false), c);
    }

    @Test
    void spaceAndEqualsSyntax() throws Exception {
        SimulationConfig c = parse("--clients", "7", "--printers=3", "--capacity", "1", "--jobs=0",
                "--produce-ms", "0", "--print-ms=9", "--seed", "-5", "--trace").config();
        assertEquals(new SimulationConfig(7, 3, 1, 0, 0, 9, -5, true), c);
    }

    @Test
    void help() throws Exception {
        Main.Options o = parse("--help");
        assertTrue(o.help());
        assertNull(o.config());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "--clients 0", "--printers 0", "--capacity 0", "--capacity -1", "--jobs -1",
            "--produce-ms -1", "--print-ms -1", "--print-ms 60001",
            "--clients abc", "--clients", "--clients --jobs 3", "--bogus 1", "stray",
            "--trace=yes", "--jobs 1 --jobs 2", "--seed 1.5",
            "--clients 1000 --jobs 10001", "--clients 2147483647 --jobs 2147483647"})
    void rejectsBadInput(String line) {
        Main.UsageException e = assertThrows(Main.UsageException.class, () -> parse(line.split(" ")));
        assertFalse(e.getMessage().isBlank());
    }

    @Test
    void badInputPrintsErrorAndUsageAndExitsTwo() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int code = Main.run(new String[] {"--capacity", "0"}, stream(out), stream(err));
        assertEquals(Main.EXIT_USAGE, code);
        String text = err.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("error: --capacity must be positive"), text);
        assertTrue(text.contains("Usage:"), text);
    }

    @Test
    void totalJobsCapIsInclusiveAndExplained() throws Exception {
        // Exactly the cap is accepted (only the config is built, nothing is run).
        assertEquals(10_000_000L, parse("--clients", "1000", "--jobs", "10000").config().totalJobs());

        Main.UsageException e = assertThrows(Main.UsageException.class,
                () -> parse("--clients", "1000", "--jobs", "10001"));
        assertEquals("--clients x --jobs must be at most 10000000 total jobs, was 1000 x 10001 = 10001000",
                e.getMessage());
    }

    @Test
    void zeroJobsRunVerifiesAndExitsZero() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int code = Main.run(new String[] {"--jobs", "0", "--printers", "3"}, stream(out), stream(err));
        assertEquals(Main.EXIT_OK, code, err.toString(StandardCharsets.UTF_8));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("VERIFIED OK"));
    }

    private static PrintStream stream(ByteArrayOutputStream bytes) {
        return new PrintStream(bytes, true, StandardCharsets.UTF_8);
    }
}
