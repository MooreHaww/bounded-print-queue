package printservice;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;

/** verify() must actually catch each kind of failure, not just pass good runs. */
class SimulationResultVerifyTest {

    private static final SimulationConfig CONFIG = new SimulationConfig(1, 1, 2, 2, 0, 0, 0, false);
    private static final List<String> GOOD_LOG = List.of("C1-J1", "C1-J2", "STOP-1");

    private static SharedStats.Completion done(String id) {
        return new SharedStats.Completion(id, "P1");
    }

    private static SimulationResult result(long submitted, List<SharedStats.Completion> completions,
                                           List<String> inserted, List<String> removed,
                                           int maxSize, int finalSize, List<String> errors) {
        return result(submitted, completions, inserted, removed, maxSize, finalSize, errors, List.of());
    }

    private static SimulationResult result(long submitted, List<SharedStats.Completion> completions,
                                           List<String> inserted, List<String> removed,
                                           int maxSize, int finalSize, List<String> errors,
                                           List<String> observerErrors) {
        return new SimulationResult(CONFIG, submitted, completions, inserted, removed,
                maxSize, finalSize, errors, observerErrors, 1, Map.of("P1", completions.size()), 1);
    }

    private static void assertProblem(SimulationResult r, Predicate<String> match) {
        List<String> problems = r.verify();
        assertTrue(problems.stream().anyMatch(match), "problem not reported: " + problems);
    }

    @Test
    void goodRunHasNoProblems() {
        SimulationResult r = result(2, List.of(done("C1-J1"), done("C1-J2")), GOOD_LOG, GOOD_LOG, 2, 0, List.of());
        assertTrue(r.verify().isEmpty(), r.verify().toString());
    }

    @Test
    void reportsLostJob() {
        assertProblem(result(2, List.of(done("C1-J1")), GOOD_LOG, GOOD_LOG, 2, 0, List.of()),
                p -> p.contains("lost") && p.contains("C1-J2"));
    }

    @Test
    void reportsDuplicatedJob() {
        assertProblem(result(2, List.of(done("C1-J1"), done("C1-J2"), done("C1-J2")),
                GOOD_LOG, GOOD_LOG, 2, 0, List.of()), p -> p.contains("duplicated") && p.contains("C1-J2"));
    }

    @Test
    void reportsUnexpectedJob() {
        assertProblem(result(2, List.of(done("C1-J1"), done("C1-J2"), done("C9-J9")),
                GOOD_LOG, GOOD_LOG, 2, 0, List.of()), p -> p.contains("unexpected") && p.contains("C9-J9"));
    }

    @Test
    void reportsWrongSubmittedCount() {
        assertProblem(result(1, List.of(done("C1-J1"), done("C1-J2")), GOOD_LOG, GOOD_LOG, 2, 0, List.of()),
                p -> p.startsWith("submitted 1"));
    }

    @Test
    void reportsFifoViolation() {
        assertProblem(result(2, List.of(done("C1-J1"), done("C1-J2")),
                GOOD_LOG, List.of("C1-J2", "C1-J1", "STOP-1"), 2, 0, List.of()), p -> p.contains("FIFO"));
    }

    @Test
    void reportsOverCapacity() {
        assertProblem(result(2, List.of(done("C1-J1"), done("C1-J2")), GOOD_LOG, GOOD_LOG, 3, 0, List.of()),
                p -> p.contains("above capacity"));
    }

    @Test
    void reportsNonEmptyQueue() {
        assertProblem(result(2, List.of(done("C1-J1"), done("C1-J2")), GOOD_LOG, GOOD_LOG, 2, 1, List.of()),
                p -> p.contains("not empty"));
    }

    @Test
    void reportsWorkerError() {
        assertProblem(result(2, List.of(done("C1-J1"), done("C1-J2")), GOOD_LOG, GOOD_LOG, 2, 0,
                List.of("P1: java.lang.RuntimeException: boom")), p -> p.contains("boom"));
    }

    @Test
    void reportsObserverError() {
        assertProblem(result(2, List.of(done("C1-J1"), done("C1-J2")), GOOD_LOG, GOOD_LOG, 2, 0, List.of(),
                List.of("onPut C1-J1: java.lang.IllegalStateException: observer broke")),
                p -> p.contains("queue observer error") && p.contains("observer broke"));
    }
}
