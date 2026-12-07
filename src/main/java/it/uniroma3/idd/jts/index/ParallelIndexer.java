package it.uniroma3.idd.jts.index;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Pure Fabrication per l'indicizzazione parallela a memoria costante:
 * limita i task in volo con {@link Semaphore} e propaga il primo errore al chiamante.
 */
final class ParallelIndexer implements AutoCloseable {

    @FunctionalInterface
    interface Task {
        void run() throws IOException;
    }

    private final ExecutorService pool;
    private final Semaphore permits;
    private final AtomicReference<Exception> failure = new AtomicReference<>();

    ParallelIndexer(int threads) {
        this.pool = Executors.newFixedThreadPool(threads);
        this.permits = new Semaphore(threads * 64);
    }

    void submit(Task task) throws IOException {
        rethrowIfFailed();
        try {
            permits.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Indicizzazione parallela interrotta", e);
        }
        pool.execute(() -> {
            try {
                task.run();
            } catch (IOException | RuntimeException e) {
                failure.compareAndSet(null, e);
            } finally {
                permits.release();
            }
        });
    }

    void await() throws IOException {
        pool.shutdown();
        try {
            pool.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Attesa indicizzazione parallela interrotta", e);
        }
        rethrowIfFailed();
    }

    @Override
    public void close() {
        pool.shutdownNow();
    }

    private void rethrowIfFailed() throws IOException {
        Exception e = failure.get();
        if (e == null) {
            return;
        }
        if (e instanceof IOException io) {
            throw io;
        }
        throw (RuntimeException) e;
    }
}
