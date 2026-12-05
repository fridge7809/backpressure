package backpressure.parse;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Per-file work on a small fixed pool (NFR-7, measured in docs/latency.md). Results come back in input order, never
 * completion order, so callers stay deterministic (NFR-3).
 */
public final class Parallel {
    private Parallel() {}

    @FunctionalInterface
    public interface Work<T, R, E extends Exception> {
        R apply(T item) throws E;
    }

    /**
     * Applies {@code work} to every item on min(items, cores) threads and returns the results in input order. If any
     * item fails, rethrows the failure of the first failing item in input order, as a sequential loop would. Two items
     * or fewer run on the calling thread: a pool costs more than it saves there.
     */
    @SuppressWarnings("unchecked")
    public static <T, R, E extends Exception> List<R> map(List<T> items, Work<T, R, E> work) throws E {
        int threads = Math.min(items.size(), Runtime.getRuntime().availableProcessors());
        var out = new ArrayList<R>(items.size());
        if (threads <= 2) {
            for (var item : items) out.add(work.apply(item));
            return out;
        }
        var pool = Executors.newFixedThreadPool(threads, r -> {
            var t = new Thread(r, "backpressure-parse");
            t.setDaemon(true);
            return t;
        });
        try {
            var futures = new ArrayList<Future<R>>(items.size());
            for (var item : items) futures.add(pool.submit(() -> work.apply(item)));
            for (var f : futures) {
                try {
                    out.add(f.get());
                } catch (ExecutionException e) {
                    var cause = e.getCause();
                    if (cause instanceof RuntimeException re) throw re;
                    if (cause instanceof Error err) throw err;
                    throw (E) cause;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            }
            return out;
        } finally {
            pool.shutdownNow();
        }
    }
}
