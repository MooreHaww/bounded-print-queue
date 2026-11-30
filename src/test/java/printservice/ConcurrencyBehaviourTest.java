package printservice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Shows that printers really print in parallel and that the queue really fills up. */
@Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class ConcurrencyBehaviourTest {

    @Test
    void slowPrintersOverlapAndQueueReachesCapacity() throws Exception {
        // Fast clients, slow printers: the queue fills to K, and several printers are busy at once.
        SimulationConfig config = new SimulationConfig(4, 4, 3, 8, 0, 40, 11, false);
        SimulationResult result = new PrintService(config).run();

        assertTrue(result.verify().isEmpty(), result.verify().toString());
        assertTrue(result.maxConcurrentPrinting() > 1,
                "expected parallel printing, max concurrent was " + result.maxConcurrentPrinting());
        assertEquals(config.capacity(), result.maxQueueSize(), "queue should reach its capacity");
    }

    @Test
    void perPrinterCountsAddUpToAllJobs() throws Exception {
        SimulationConfig config = new SimulationConfig(3, 3, 2, 10, 0, 2, 12, false);
        SimulationResult result = new PrintService(config).run();

        int sum = result.perPrinterCounts().values().stream().mapToInt(Integer::intValue).sum();
        assertEquals(config.totalJobs(), sum);
        assertEquals(config.printers(), result.perPrinterCounts().size());
        assertTrue(result.elapsedNanos() > 0);
    }
}
