package printservice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Runs the whole service many times per configuration. Every run must pass
 * verify(). A deadlock makes the per-config timeout fail the test instead of
 * hanging the build.
 */
class PrintServiceStressTest {

    private static SimulationConfig cfg(int p, int c, int k, int j, int produceMs, int printMs, long seed) {
        return new SimulationConfig(p, c, k, j, produceMs, printMs, seed, false);
    }

    static Stream<Arguments> configs() {
        return Stream.of(
                Arguments.of("K=1, many clients and printers", cfg(8, 8, 1, 25, 0, 0, 1), 100),
                Arguments.of("K=1, tiny delays", cfg(6, 6, 1, 10, 1, 1, 2), 5),
                Arguments.of("many clients, few printers", cfg(16, 2, 3, 20, 0, 0, 3), 100),
                Arguments.of("few clients, many printers", cfg(2, 16, 3, 40, 0, 0, 4), 100),
                Arguments.of("J=0 (only stop jobs)", cfg(5, 7, 2, 0, 0, 0, 5), 100),
                Arguments.of("J=0, K=1, more printers than capacity", cfg(1, 9, 1, 0, 0, 0, 6), 100),
                Arguments.of("zero delays, heavy contention", cfg(12, 12, 2, 200, 0, 0, 7), 40),
                Arguments.of("single client, single printer", cfg(1, 1, 1, 100, 0, 0, 8), 60),
                Arguments.of("capacity larger than total jobs", cfg(3, 2, 64, 5, 0, 0, 9), 100));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("configs")
    @Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void everyRunVerifies(String label, SimulationConfig config, int repetitions) throws Exception {
        for (int rep = 1; rep <= repetitions; rep++) {
            SimulationResult result = new PrintService(config).run();
            List<String> problems = result.verify();
            assertTrue(problems.isEmpty(), label + ", run " + rep + ": " + problems);
            assertEquals(config.totalJobs(), result.completedCount());
            assertTrue(result.maxQueueSize() <= config.capacity());
        }
    }
}
