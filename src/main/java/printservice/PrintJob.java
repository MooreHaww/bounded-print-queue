package printservice;

import java.util.Objects;

/**
 * An immutable print job. Ordinary jobs have ids like {@code C2-J5}
 * (client 2, its 5th job). Stop jobs ("poison pills") have ids like
 * {@code STOP-1} and tell a printer to exit.
 */
public final class PrintJob {

    private final String id;
    private final boolean stop;

    private PrintJob(String id, boolean stop) {
        this.id = Objects.requireNonNull(id, "id");
        this.stop = stop;
    }

    /** Creates the {@code seq}-th ordinary job of client {@code client}. Both start at 1. */
    public static PrintJob of(int client, int seq) {
        if (client < 1 || seq < 1) {
            throw new IllegalArgumentException("client and seq must be >= 1");
        }
        return new PrintJob(idFor(client, seq), false);
    }

    /** Creates the {@code n}-th stop job. */
    public static PrintJob stop(int n) {
        if (n < 1) {
            throw new IllegalArgumentException("n must be >= 1");
        }
        return new PrintJob("STOP-" + n, true);
    }

    /** The id an ordinary job of this client and sequence number has. */
    public static String idFor(int client, int seq) {
        return "C" + client + "-J" + seq;
    }

    public String id() {
        return id;
    }

    public boolean isStop() {
        return stop;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof PrintJob other && id.equals(other.id) && stop == other.stop;
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return id;
    }
}
