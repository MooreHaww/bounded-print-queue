package printservice;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Semaphore;

/**
 * A bounded FIFO queue of print jobs, synchronized only with semaphores.
 *
 * <table>
 *   <caption>Semaphores</caption>
 *   <tr><th>semaphore</th><th>initial</th><th>meaning</th></tr>
 *   <tr><td>spaces</td><td>capacity</td><td>free slots; put waits on it</td></tr>
 *   <tr><td>items</td><td>0</td><td>filled slots; take waits on it</td></tr>
 *   <tr><td>mutex</td><td>1</td><td>exclusive access to the array and counters</td></tr>
 * </table>
 *
 * <p>The counting semaphore is always acquired before the mutex, and the
 * mutex is never held while waiting on a counting semaphore. A thread holding
 * the mutex therefore never waits on another queue semaphore. When tracing is
 * on it can briefly wait for the {@link Tracer}'s own mutex, whose holder never
 * waits on a queue semaphore, so no cycle (deadlock) can form. All three
 * semaphores are fair (FIFO hand-off among waiting threads).
 *
 * <p>Memory visibility: every read and write of {@code buffer}, {@code head},
 * {@code tail}, {@code count} and the audit state happens while holding
 * {@code mutex}. A {@code release()} happens-before the next successful
 * {@code acquire()} of the same semaphore, so each holder sees the writes
 * of the previous holder.
 */
public final class BoundedPrintQueue {

    private final int capacity;
    private final PrintJob[] buffer;
    private int head;   // index of the next job to take
    private int tail;   // index of the next free slot to put into
    private int count;  // number of jobs currently stored

    private final Semaphore spaces;
    private final Semaphore items;
    private final Semaphore mutex;

    private final boolean audit;
    private final QueueObserver observer;
    private final List<String> insertionLog;
    private final List<String> removalLog;
    private final List<String> observerErrors = new ArrayList<>();
    private int maxObservedSize;

    /** A queue with no audit logs and no observer. */
    public BoundedPrintQueue(int capacity) {
        this(capacity, false, null);
    }

    /**
     * @param capacity maximum number of stored jobs, must be positive
     * @param audit    if true, record insertion and removal order and the max observed size
     * @param observer optional callback invoked under the mutex, may be null
     */
    public BoundedPrintQueue(int capacity, boolean audit, QueueObserver observer) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive, was " + capacity);
        }
        this.capacity = capacity;
        this.buffer = new PrintJob[capacity];
        this.spaces = new Semaphore(capacity, true);
        this.items = new Semaphore(0, true);
        this.mutex = new Semaphore(1, true);
        this.audit = audit;
        this.observer = observer;
        this.insertionLog = audit ? new ArrayList<>() : null;
        this.removalLog = audit ? new ArrayList<>() : null;
    }

    /**
     * Appends a job, blocking while the queue is full.
     *
     * @throws NullPointerException if {@code job} is null
     * @throws InterruptedException if interrupted while waiting; the queue is left unchanged
     */
    public void put(PrintJob job) throws InterruptedException {
        Objects.requireNonNull(job, "job");
        spaces.acquire();                    // wait for a free slot
        try {
            mutex.acquire();                 // then enter the critical section
        } catch (InterruptedException e) {
            spaces.release();                // give the slot back so no permit leaks
            throw e;
        }
        boolean inserted = false;
        try {
            if (count == capacity) {
                throw new IllegalStateException("overflow: count=" + count + " capacity=" + capacity);
            }
            buffer[tail] = job;
            tail = (tail + 1) % capacity;
            count++;
            inserted = true;
            if (audit) {
                insertionLog.add(job.id());
                if (count > maxObservedSize) {
                    maxObservedSize = count;
                }
            }
            notifyObserver(true, job);
        } finally {
            mutex.release();
            if (inserted) {
                items.release();             // announce the new item
            } else {
                spaces.release();            // invariant failure: return the unused slot permit
            }
        }
    }

    /**
     * Removes and returns the oldest job, blocking while the queue is empty.
     *
     * @throws InterruptedException if interrupted while waiting; the queue is left unchanged
     */
    public PrintJob take() throws InterruptedException {
        items.acquire();                     // wait for an item
        try {
            mutex.acquire();                 // then enter the critical section
        } catch (InterruptedException e) {
            items.release();                 // give the item permit back so no permit leaks
            throw e;
        }
        PrintJob job = null;
        try {
            if (count == 0) {
                throw new IllegalStateException("underflow: count=0");
            }
            job = buffer[head];
            buffer[head] = null;
            head = (head + 1) % capacity;
            count--;
            if (audit) {
                removalLog.add(job.id());
            }
            notifyObserver(false, job);
        } finally {
            mutex.release();
            if (job != null) {
                spaces.release();            // announce the freed slot
            } else {
                items.release();             // invariant failure: return the unused item permit
            }
        }
        return job;
    }

    /**
     * Calls the observer, if any. Must be called while holding {@code mutex}.
     * The operation has already happened, so an exception from the observer
     * must not escape: otherwise put would throw although the job was stored,
     * and take would throw after removing a job (losing it). The failure is
     * recorded instead and reported by {@link #observerErrors()}.
     */
    private void notifyObserver(boolean isPut, PrintJob job) {
        if (observer == null) {
            return;
        }
        try {
            if (isPut) {
                observer.onPut(job, count, capacity);
            } else {
                observer.onTake(job, count, capacity);
            }
        } catch (RuntimeException e) {
            observerErrors.add((isPut ? "onPut " : "onTake ") + job.id() + ": " + e);
        }
    }

    public int capacity() {
        return capacity;
    }

    /** Exceptions thrown by the observer, in order (copy). Empty if there were none. */
    public List<String> observerErrors() {
        mutex.acquireUninterruptibly();
        try {
            return List.copyOf(observerErrors);
        } finally {
            mutex.release();
        }
    }

    /** Current number of stored jobs (a snapshot). */
    public int size() {
        mutex.acquireUninterruptibly();
        try {
            return count;
        } finally {
            mutex.release();
        }
    }

    public boolean isAuditEnabled() {
        return audit;
    }

    /** Ids in the order they were inserted (copy). Requires audit mode. */
    public List<String> insertionLog() {
        requireAudit();
        mutex.acquireUninterruptibly();
        try {
            return List.copyOf(insertionLog);
        } finally {
            mutex.release();
        }
    }

    /** Ids in the order they were removed (copy). Requires audit mode. */
    public List<String> removalLog() {
        requireAudit();
        mutex.acquireUninterruptibly();
        try {
            return List.copyOf(removalLog);
        } finally {
            mutex.release();
        }
    }

    /** Largest size ever observed right after a put. Requires audit mode. */
    public int maxObservedSize() {
        requireAudit();
        mutex.acquireUninterruptibly();
        try {
            return maxObservedSize;
        } finally {
            mutex.release();
        }
    }

    private void requireAudit() {
        if (!audit) {
            throw new IllegalStateException("audit mode is not enabled");
        }
    }
}
