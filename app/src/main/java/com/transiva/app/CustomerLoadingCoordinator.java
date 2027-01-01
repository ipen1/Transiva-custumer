package com.transiva.app;

import java.net.HttpURLConnection;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/** Screen-owned, bounded loading work. Optional reads have their own single worker. */
public final class CustomerLoadingCoordinator {
    public enum State { QUEUED, LOADING, READY, ERROR, CANCELLED }
    public static final int ORDER=-2, CHECKOUT=-1, CONTENT=0, SEARCH=1, OPTIONAL=2, PREFETCH=3;
    private static final AtomicLong SEQUENCE=new AtomicLong(), REJECTED=new AtomicLong(), EXPIRED=new AtomicLong(), CANCELLED=new AtomicLong(), WAIT_MS=new AtomicLong(), STARTED=new AtomicLong();
    private static final Semaphore CAPACITY=new Semaphore(64), CHECKOUT_CAPACITY=new Semaphore(12), ORDER_CAPACITY=new Semaphore(8);
    private static Semaphore permits(int priority){return priority==ORDER?ORDER_CAPACITY:priority==CHECKOUT?CHECKOUT_CAPACITY:CAPACITY;}
    private static ThreadPoolExecutor pool(int count,String label){
        ThreadPoolExecutor pool=new ThreadPoolExecutor(count,count,30,TimeUnit.SECONDS,new PriorityBlockingQueue<Runnable>(),r->{Thread t=new Thread(r,label);t.setDaemon(true);return t;});pool.allowCoreThreadTimeOut(true);return pool;
    }
    private static final ThreadPoolExecutor FOREGROUND=pool(3,"transiva-content"), BACKGROUND=pool(1,"transiva-optional"), CHECKOUT_POOL=pool(3,"transiva-checkout"), ORDER_POOL=pool(2,"transiva-order"), PREFETCH_POOL=pool(2,"transiva-prefetch");
    private static final ThreadLocal<Job> CURRENT=new ThreadLocal<>();
    private final Map<String,Job> jobs=new HashMap<>();
    // Only named request generations live here. Unnamed completed tasks cannot evict a named callback.
    private final Map<String,Job> latest=new HashMap<>();
    private boolean destroyed;
    private final class Job extends FutureTask<Void> implements Comparable<Job> {
        final String key;final int priority;final boolean named;final long sequence=SEQUENCE.incrementAndGet(),queuedAt=System.nanoTime(),maxQueueNanos;
        final Runnable rejected;final ThreadPoolExecutor executor;
        volatile CustomerLoadingCoordinator.State state=CustomerLoadingCoordinator.State.QUEUED;
        volatile HttpURLConnection connection;
        final java.util.concurrent.atomic.AtomicBoolean entered=new java.util.concurrent.atomic.AtomicBoolean(),released=new java.util.concurrent.atomic.AtomicBoolean();
        void releasePermit(){if(released.compareAndSet(false,true))permits(priority).release();}
        Job(String key,int priority,boolean named,Runnable task,Runnable rejected,long maxQueueMs){super(task,null);this.key=key;this.priority=priority;this.named=named;this.rejected=rejected;this.maxQueueNanos=TimeUnit.MILLISECONDS.toNanos(maxQueueMs);executor=priority==ORDER?ORDER_POOL:priority==CHECKOUT?CHECKOUT_POOL:priority==PREFETCH?PREFETCH_POOL:priority>=OPTIONAL?BACKGROUND:FOREGROUND;}
        boolean current(){synchronized(CustomerLoadingCoordinator.this){return !destroyed&&!isCancelled()&&(!named||latest.get(key)==this);}}
        public int compareTo(Job b){int p=Integer.compare(priority,b.priority);return p!=0?p:Long.compare(sequence,b.sequence);}
        @Override public void run(){
            entered.set(true);
            try{
            if(isCancelled())return;
            long waited=System.nanoTime()-queuedAt;
            if(waited>maxQueueNanos){EXPIRED.incrementAndGet();cancel(false);if(rejected!=null)rejected.run();return;}
            WAIT_MS.addAndGet(TimeUnit.NANOSECONDS.toMillis(waited));STARTED.incrementAndGet();CURRENT.set(this);state=CustomerLoadingCoordinator.State.LOADING;
            try{super.run();}finally{CURRENT.remove();}
            }finally{releasePermit();}
        }
        @Override public boolean cancel(boolean interrupt){boolean result=super.cancel(interrupt);if(result)CANCELLED.incrementAndGet();HttpURLConnection c=connection;CustomerReadDeadline.disconnectAsync(c);executor.remove(this);return result;}
        @Override protected void done(){
            if(isCancelled())state=CustomerLoadingCoordinator.State.CANCELLED;
            else try{get();if(state!=CustomerLoadingCoordinator.State.ERROR)state=CustomerLoadingCoordinator.State.READY;}catch(Exception e){state=CustomerLoadingCoordinator.State.ERROR;}
            synchronized(CustomerLoadingCoordinator.this){if(jobs.get(key)==this)jobs.remove(key);}
            if(!entered.get())releasePermit();
        }
    }
    public Future<?> execute(String key,int priority,Runnable task,Runnable rejected){return execute(key,priority,task,rejected,30000L);}
    synchronized Future<?> execute(String key,int priority,Runnable task,Runnable rejected,long maxQueueMs){
        if(destroyed||task==null)return null;
        boolean named=key!=null;if(!named)key="task-"+SEQUENCE.incrementAndGet();else cancel(key);
        if(!permits(priority).tryAcquire()){REJECTED.incrementAndGet();if(rejected!=null)rejected.run();return null;}
        Job job=new Job(key,priority,named,task,rejected,Math.max(1,maxQueueMs));jobs.put(key,job);if(named)latest.put(key,job);try{job.executor.execute(job);return job;}catch(RejectedExecutionException error){REJECTED.incrementAndGet();job.cancel(false);if(latest.get(key)==job)latest.remove(key);if(rejected!=null)rejected.run();return null;}
    }
    public synchronized void cancel(String key){Job old=jobs.remove(key);latest.remove(key);if(old!=null)old.cancel(true);}
    public synchronized State state(String key){Job job=latest.get(key);return job==null?State.CANCELLED:job.state;}
    public synchronized void destroy(){destroyed=true;for(Job j:new ArrayList<>(jobs.values()))j.cancel(true);jobs.clear();latest.clear();}
    static Runnable guardCurrent(Runnable task){Job job=CURRENT.get();return job==null?task:()->{if(job.current())task.run();};}
    static void reportFailure(){Job job=CURRENT.get();if(job!=null&&!job.isCancelled())job.state=CustomerLoadingCoordinator.State.ERROR;}
    static void attach(HttpURLConnection c)throws InterruptedException{Job j=CURRENT.get();if(j!=null){j.connection=c;if(j.isCancelled()){c.disconnect();throw new InterruptedException("Cancelled");}}}
    static void detach(HttpURLConnection c){Job j=CURRENT.get();if(j!=null&&j.connection==c)j.connection=null;}
    public static Map<String,Long> metrics(){Map<String,Long> values=new LinkedHashMap<>();values.put("started",STARTED.get());values.put("wait_ms",WAIT_MS.get());values.put("rejected",REJECTED.get());values.put("expired",EXPIRED.get());values.put("cancelled",CANCELLED.get());values.put("queued",(long)(FOREGROUND.getQueue().size()+BACKGROUND.getQueue().size()+CHECKOUT_POOL.getQueue().size()+ORDER_POOL.getQueue().size()+PREFETCH_POOL.getQueue().size()));return Collections.unmodifiableMap(values);}
}
