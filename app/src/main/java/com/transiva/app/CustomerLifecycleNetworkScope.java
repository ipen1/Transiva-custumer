package com.transiva.app;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import android.os.Handler;

/**
 * Activity-owned network/thread scope. Tasks are interrupted/cancelled when the Activity is
 * destroyed so late callbacks cannot continue doing expensive work against a dead screen.
 * This does not alter business state or database order statuses.
 */
public final class CustomerLifecycleNetworkScope {
    private final CustomerTransportSession session = captureSession();
    private static CustomerTransportSession captureSession(){android.app.Application app=TransivaCustomerApplication.appContext();return app==null?null:CustomerTransportSession.capture(app);}
    private boolean acceptsSession(){android.app.Application app=TransivaCustomerApplication.appContext();return session==null||app==null||session.matches(app);}
    private final AtomicBoolean destroyed = new AtomicBoolean(false);
    private final CustomerLoadingCoordinator orderLoading=new CustomerLoadingCoordinator();
    private final Set<Future<?>> futures = java.util.Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final Set<Thread> threads = java.util.Collections.newSetFromMap(new ConcurrentHashMap<>());

    public Future<?> execute(Runnable task) { return execute(task, null); }
    public Future<?> execute(Runnable task, Runnable rejected) {return executeInternal(task,rejected,false);}
    public Future<?> executeOrder(Runnable task,Runnable rejected){return executeInternal(task,rejected,true);}
    private Future<?> executeInternal(Runnable task,Runnable rejected,boolean critical) {
        if (task == null || destroyed.get()) return null;
        final Future<?>[] holder = new Future<?>[1];
        Runnable work=() -> {
            try {
                if (destroyed.get() || Thread.currentThread().isInterrupted() || !acceptsSession()) return;
                threads.add(Thread.currentThread());
                if(session!=null)CustomerTransportSession.bind(session);task.run();
            } finally {
                CustomerTransportSession.clearOwner();threads.remove(Thread.currentThread());
                Future<?> f = holder[0];
                if (f != null) futures.remove(f);
            }
        };
        Runnable reject=()->{if(!destroyed.get()&&rejected!=null)rejected.run();};
        Future<?> future=critical?orderLoading.execute(null,CustomerLoadingCoordinator.ORDER,work,reject,8000L):TransivaNetworkExecutor.execute(work,reject);
        holder[0] = future;
        if (future != null) {
            if (destroyed.get()) future.cancel(true);
            else {
                futures.add(future);
                if (future.isDone()) futures.remove(future);
            }
        }
        return future;
    }

    /** Compatibility path for existing named/manual Thread code while making it lifecycle-owned. */
    public Thread newThread(Runnable task) { return newThread(task, null); }

    public Thread newThread(Runnable task, String name) {
        Runnable wrapped = () -> {
            try { if (destroyed.get() || Thread.currentThread().isInterrupted() || !acceptsSession()) return;
                if(session!=null)CustomerTransportSession.bind(session);task.run();
            } finally { CustomerTransportSession.clearOwner();threads.remove(Thread.currentThread()); }
        };
        Thread t = name == null ? new Thread(wrapped) : new Thread(wrapped, name);
        if (destroyed.get()) { t.interrupt(); return t; }
        threads.add(t);
        return t;
    }


    public boolean post(Handler handler, Runnable task) {
        if (handler == null || task == null || destroyed.get()) return false;
        return handler.post(() -> {
            if (!destroyed.get() && acceptsSession()) task.run();
        });
    }

    public boolean isDestroyed() { return destroyed.get(); }

    public void destroy() {
        if (!destroyed.compareAndSet(false, true)) return;
        orderLoading.destroy();
        for (Future<?> f : futures) {
            try { f.cancel(true); } catch (Exception ignored) {}
        }
        futures.clear();
        for (Thread t : threads) {
            try { t.interrupt(); CustomerRequestCancellation.cancel(t); } catch (Exception ignored) {}
        }
        threads.clear();
    }
}
