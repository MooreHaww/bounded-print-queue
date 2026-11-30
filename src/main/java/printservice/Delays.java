package printservice;

import java.util.Random;

/** Simulated work: a random sleep. Never called while holding any semaphore. */
final class Delays {

    private Delays() {
    }

    /** Sleeps a random whole number of milliseconds in [0, maxMs]. */
    static void sleepUpTo(int maxMs, Random random) throws InterruptedException {
        if (maxMs <= 0) {
            return;
        }
        int ms = random.nextInt(maxMs + 1);
        if (ms > 0) {
            Thread.sleep(ms);
        }
    }
}
