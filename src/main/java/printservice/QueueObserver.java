package printservice;

/**
 * Optional callback for queue events. Both methods are called while the
 * queue's mutex is held, so the order of calls is the real order of
 * operations on the queue. Implementations must be quick and must never
 * call back into the queue (that would self-deadlock on the mutex).
 * A RuntimeException thrown here does not escape put/take: the queue
 * records it (see {@link BoundedPrintQueue#observerErrors()}) and the
 * operation completes normally.
 */
public interface QueueObserver {

    /** Called right after {@code job} was inserted; {@code sizeAfter} includes it. */
    void onPut(PrintJob job, int sizeAfter, int capacity);

    /** Called right after {@code job} was removed; {@code sizeAfter} excludes it. */
    void onTake(PrintJob job, int sizeAfter, int capacity);
}
