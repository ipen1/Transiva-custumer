package com.transiva.app;

import android.os.SystemClock;

import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Deadline for a single read. Socket cancellation never runs on the UI thread. */
final class CustomerReadDeadline implements AutoCloseable {
    private static final ScheduledThreadPoolExecutor TIMER = new ScheduledThreadPoolExecutor(2, task -> {
        Thread thread = new Thread(task, "transiva-http-deadline");
        thread.setDaemon(true);
        return thread;
    });
    static { TIMER.setRemoveOnCancelPolicy(true); }

    private static final java.util.concurrent.ThreadPoolExecutor CANCEL =
            new java.util.concurrent.ThreadPoolExecutor(2,2,20L,TimeUnit.SECONDS,
            new java.util.concurrent.ArrayBlockingQueue<>(32), task -> {
                Thread t=new Thread(task,"transiva-read-cancel");t.setDaemon(true);return t;
            },new java.util.concurrent.ThreadPoolExecutor.DiscardPolicy());
    static { CANCEL.allowCoreThreadTimeOut(true); }
    // Never execute disconnect on the UI or deadline scheduler. Socket timeouts
    // and the generation/deadline checks remain authoritative if the lane is full.
    static void disconnectAsync(HttpURLConnection c) {
        if(c!=null)CANCEL.execute(()->{try{c.disconnect();}catch(RuntimeException ignored){}});
    }
    final long endAt;
    private final AtomicReference<HttpURLConnection> socket = new AtomicReference<>();
    private final ScheduledFuture<?> timeout;

    CustomerReadDeadline(int budgetMs) {
        endAt = SystemClock.elapsedRealtime() + budgetMs;
        timeout = TIMER.schedule(() -> {
            HttpURLConnection connection = socket.getAndSet(null);
            disconnectAsync(connection);
        }, budgetMs, TimeUnit.MILLISECONDS);
    }

    void attach(HttpURLConnection connection) throws SocketTimeoutException {
        socket.set(connection);
        if (SystemClock.elapsedRealtime() >= endAt) {
            socket.compareAndSet(connection, null);
            throw new SocketTimeoutException("Waktu permintaan habis");
        }
    }

    void detach(HttpURLConnection connection) {
        socket.compareAndSet(connection, null);
    }

    @Override public void close() {
        timeout.cancel(false);
    }
}
