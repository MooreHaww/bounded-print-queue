package printservice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class BoundedPrintQueueTest {

    private static PrintJob job(int client, int seq) {
        return PrintJob.of(client, seq);
    }

    /** Waits (test-side polling is fine) until the thread is parked or the deadline passes. */
    static void awaitWaiting(Thread t) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (t.getState() != Thread.State.WAITING) {
            if (!t.isAlive()) {
                fail("thread " + t.getName() + " finished instead of blocking");
            }
            if (System.nanoTime() > deadline) {
                fail("thread " + t.getName() + " never blocked, state=" + t.getState());
            }
            Thread.sleep(1);
        }
    }

    /** Starts a thread that runs the action and stores any thrown exception. */
    private static Thread start(String name, ThrowingRunnable action, AtomicReference<Throwable> error) {
        Thread t = new Thread(() -> {
            try {
                action.run();
            } catch (Throwable e) {
                error.set(e);
            }
        }, name);
        t.setDaemon(true);
        t.start();
        return t;
    }

    interface ThrowingRunnable {
        void run() throws Exception;
    }

    @Test
    void rejectsNonPositiveCapacity() {
        assertThrows(IllegalArgumentException.class, () -> new BoundedPrintQueue(0));
        assertThrows(IllegalArgumentException.class, () -> new BoundedPrintQueue(-3));
    }

    @Test
    void rejectsNullJob() {
        BoundedPrintQueue q = new BoundedPrintQueue(2);
        assertThrows(NullPointerException.class, () -> q.put(null));
        assertEquals(0, q.size());
    }

    @Test
    void nullRejectionDoesNotConsumeASlot() throws Exception {
        BoundedPrintQueue q = new BoundedPrintQueue(1);
        assertThrows(NullPointerException.class, () -> q.put(null));
        q.put(job(1, 1)); // would block forever if the null put had taken the only slot
        assertEquals(1, q.size());
    }

    @Test
    void keepsFifoOrder() throws Exception {
        BoundedPrintQueue q = new BoundedPrintQueue(5);
        for (int i = 1; i <= 5; i++) {
            q.put(job(1, i));
        }
        for (int i = 1; i <= 5; i++) {
            assertEquals(PrintJob.idFor(1, i), q.take().id());
        }
        assertEquals(0, q.size());
    }

    @Test
    void wrapsAroundTheCircularBuffer() throws Exception {
        BoundedPrintQueue q = new BoundedPrintQueue(3, true, null);
        List<String> expected = new ArrayList<>();
        int next = 1;
        // keep two items in flight so head and tail cross the array end many times
        q.put(job(1, next)); expected.add(PrintJob.idFor(1, next++));
        q.put(job(1, next)); expected.add(PrintJob.idFor(1, next++));
        List<String> taken = new ArrayList<>();
        for (int round = 0; round < 10; round++) {
            q.put(job(1, next)); expected.add(PrintJob.idFor(1, next++));
            taken.add(q.take().id());
        }
        taken.add(q.take().id());
        taken.add(q.take().id());
        assertEquals(expected, taken);
        assertEquals(expected, q.insertionLog());
        assertEquals(expected, q.removalLog());
        assertEquals(3, q.maxObservedSize());
        assertEquals(0, q.size());
    }

    @Test
    void putOnFullQueueBlocksUntilTake() throws Exception {
        BoundedPrintQueue q = new BoundedPrintQueue(2);
        q.put(job(1, 1));
        q.put(job(1, 2));
        AtomicReference<Throwable> err = new AtomicReference<>();
        Thread producer = start("producer", () -> q.put(job(1, 3)), err);

        awaitWaiting(producer);
        assertEquals(2, q.size());

        assertEquals("C1-J1", q.take().id());
        producer.join(5000);
        assertFalse(producer.isAlive(), "put should finish after a take");
        assertNull(err.get());
        assertEquals("C1-J2", q.take().id());
        assertEquals("C1-J3", q.take().id());
    }

    @Test
    void takeOnEmptyQueueBlocksUntilPut() throws Exception {
        BoundedPrintQueue q = new BoundedPrintQueue(2);
        AtomicReference<PrintJob> got = new AtomicReference<>();
        AtomicReference<Throwable> err = new AtomicReference<>();
        Thread consumer = start("consumer", () -> got.set(q.take()), err);

        awaitWaiting(consumer);
        assertNull(got.get());

        q.put(job(4, 1));
        consumer.join(5000);
        assertFalse(consumer.isAlive(), "take should finish after a put");
        assertNull(err.get());
        assertEquals("C4-J1", got.get().id());
        assertEquals(0, q.size());
    }

    @Test
    void interruptedBlockedPutLeavesQueueUsableAndLeaksNoPermit() throws Exception {
        int k = 2;
        BoundedPrintQueue q = new BoundedPrintQueue(k);
        q.put(job(1, 1));
        q.put(job(1, 2));
        AtomicReference<Throwable> err = new AtomicReference<>();
        Thread producer = start("producer", () -> q.put(job(9, 9)), err);
        awaitWaiting(producer);

        producer.interrupt();
        producer.join(5000);
        assertTrue(err.get() instanceof InterruptedException, "expected InterruptedException, got " + err.get());
        assertEquals(k, q.size());

        assertEquals("C1-J1", q.take().id());
        assertEquals("C1-J2", q.take().id());
        assertNoPermitLeak(q, k);
    }

    @Test
    void interruptedBlockedTakeLeavesQueueUsableAndLeaksNoPermit() throws Exception {
        int k = 2;
        BoundedPrintQueue q = new BoundedPrintQueue(k);
        AtomicReference<Throwable> err = new AtomicReference<>();
        Thread consumer = start("consumer", q::take, err);
        awaitWaiting(consumer);

        consumer.interrupt();
        consumer.join(5000);
        assertTrue(err.get() instanceof InterruptedException, "expected InterruptedException, got " + err.get());
        assertEquals(0, q.size());

        // If the interrupted take had kept an item permit, this take would not block.
        AtomicReference<Throwable> err2 = new AtomicReference<>();
        Thread consumer2 = start("consumer2", q::take, err2);
        awaitWaiting(consumer2);
        q.put(job(1, 1));
        consumer2.join(5000);
        assertFalse(consumer2.isAlive());
        assertNull(err2.get());
        assertNoPermitLeak(q, k);
    }

    @Test
    void interruptWhileWaitingForMutexInPutReturnsTheSpacePermit() throws Exception {
        int k = 2;
        CountDownLatch inside = new CountDownLatch(1);
        Semaphore gate = new Semaphore(0);
        BoundedPrintQueue q = new BoundedPrintQueue(k, false, new QueueObserver() {
            @Override
            public void onPut(PrintJob job, int sizeAfter, int capacity) {
                if (job.id().equals("C1-J1")) {
                    inside.countDown();
                    gate.acquireUninterruptibly();   // hold the mutex on purpose
                }
            }

            @Override
            public void onTake(PrintJob job, int sizeAfter, int capacity) {
            }
        });
        AtomicReference<Throwable> errA = new AtomicReference<>();
        AtomicReference<Throwable> errB = new AtomicReference<>();
        Thread a = start("holder", () -> q.put(job(1, 1)), errA);
        inside.await();
        Thread b = start("victim", () -> q.put(job(2, 1)), errB); // gets a space, then waits on mutex
        awaitWaiting(b);
        b.interrupt();
        b.join(5000);
        assertTrue(errB.get() instanceof InterruptedException, "expected InterruptedException, got " + errB.get());
        gate.release();
        a.join(5000);
        assertNull(errA.get());

        assertEquals(1, q.size());
        q.put(job(3, 1)); // blocks forever (test timeout) if B leaked its space permit
        assertEquals("C1-J1", q.take().id());
        assertEquals("C3-J1", q.take().id());
        assertNoPermitLeak(q, k);
    }

    @Test
    void interruptWhileWaitingForMutexInTakeReturnsTheItemPermit() throws Exception {
        int k = 2;
        CountDownLatch inside = new CountDownLatch(1);
        Semaphore gate = new Semaphore(0);
        BoundedPrintQueue q = new BoundedPrintQueue(k, false, new QueueObserver() {
            @Override
            public void onPut(PrintJob job, int sizeAfter, int capacity) {
            }

            @Override
            public void onTake(PrintJob job, int sizeAfter, int capacity) {
                if (job.id().equals("C1-J1")) {
                    inside.countDown();
                    gate.acquireUninterruptibly();   // hold the mutex on purpose
                }
            }
        });
        q.put(job(1, 1));
        q.put(job(1, 2));
        AtomicReference<Throwable> errA = new AtomicReference<>();
        AtomicReference<Throwable> errB = new AtomicReference<>();
        Thread a = start("holder", q::take, errA);
        inside.await();
        Thread b = start("victim", q::take, errB); // gets an item permit, then waits on mutex
        awaitWaiting(b);
        b.interrupt();
        b.join(5000);
        assertTrue(errB.get() instanceof InterruptedException, "expected InterruptedException, got " + errB.get());
        gate.release();
        a.join(5000);
        assertNull(errA.get());

        assertEquals(1, q.size());
        assertEquals("C1-J2", q.take().id()); // blocks forever if B leaked its item permit
        assertNoPermitLeak(q, k);
    }

    @Test
    void throwingObserverIsRecordedAndPutTakeStillComplete() throws Exception {
        int k = 2;
        QueueObserver broken = new QueueObserver() {
            @Override
            public void onPut(PrintJob job, int sizeAfter, int capacity) {
                throw new IllegalStateException("put observer broke");
            }

            @Override
            public void onTake(PrintJob job, int sizeAfter, int capacity) {
                throw new IllegalStateException("take observer broke");
            }
        };
        BoundedPrintQueue q = new BoundedPrintQueue(k, true, broken);

        q.put(job(1, 1));                         // must return normally: the job is stored
        q.put(job(1, 2));
        assertEquals("C1-J1", q.take().id());     // must return the job, not lose it
        assertEquals("C1-J2", q.take().id());

        assertEquals(List.of(
                "onPut C1-J1: java.lang.IllegalStateException: put observer broke",
                "onPut C1-J2: java.lang.IllegalStateException: put observer broke",
                "onTake C1-J1: java.lang.IllegalStateException: take observer broke",
                "onTake C1-J2: java.lang.IllegalStateException: take observer broke"),
                q.observerErrors());
        assertEquals(List.of("C1-J1", "C1-J2"), q.insertionLog());
        assertEquals(List.of("C1-J1", "C1-J2"), q.removalLog());
        assertNoPermitLeak(q, k);                 // mutex and counting permits all released
    }

    @Test
    void noObserverErrorsByDefault() throws Exception {
        BoundedPrintQueue q = new BoundedPrintQueue(1);
        q.put(job(1, 1));
        q.take();
        assertEquals(List.of(), q.observerErrors());
    }

    @Test
    void auditAccessorsRequireAuditMode() {
        BoundedPrintQueue q = new BoundedPrintQueue(1);
        assertThrows(IllegalStateException.class, q::insertionLog);
        assertThrows(IllegalStateException.class, q::removalLog);
        assertThrows(IllegalStateException.class, q::maxObservedSize);
    }

    /**
     * Checks, by behaviour only, that an empty queue has exactly k space permits
     * and no item permits: k puts succeed without blocking, the (k+1)-th put blocks,
     * and after draining, a take blocks.
     */
    private static void assertNoPermitLeak(BoundedPrintQueue q, int k) throws Exception {
        assertEquals(0, q.size());
        for (int i = 1; i <= k; i++) {
            q.put(job(7, i)); // a lost space permit would block here (test timeout)
        }
        AtomicReference<Throwable> err = new AtomicReference<>();
        Thread extra = start("extra-put", () -> q.put(job(7, k + 1)), err);
        awaitWaiting(extra); // an extra space permit would let this finish
        for (int i = 1; i <= k + 1; i++) {
            assertEquals(PrintJob.idFor(7, i), q.take().id());
        }
        extra.join(5000);
        assertNull(err.get());

        AtomicReference<Throwable> err2 = new AtomicReference<>();
        Thread extraTake = start("extra-take", q::take, err2);
        awaitWaiting(extraTake); // an extra item permit would let this hit underflow
        extraTake.interrupt();
        extraTake.join(5000);
        assertTrue(err2.get() instanceof InterruptedException, "expected a blocked take, got " + err2.get());
    }
}
