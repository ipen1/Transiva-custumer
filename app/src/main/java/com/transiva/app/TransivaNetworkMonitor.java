package com.transiva.app;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.SystemClock;
import java.util.concurrent.atomic.AtomicLong;

import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/** Lightweight process-wide network health monitor. No location or personal data is collected. */
public final class TransivaNetworkMonitor {
    public interface Listener { void onNetworkChanged(State state); }
    public enum State { OFFLINE, CONNECTED, VALIDATED }

    private static final Set<Listener> LISTENERS = new CopyOnWriteArraySet<>();
    private static volatile State state = State.OFFLINE;
    private static volatile boolean installed;
    private static ConnectivityManager.NetworkCallback callback;
    private static volatile ConnectivityManager manager;
    private static final AtomicLong LAST_CHECK=new AtomicLong(-1000L);
    private static final Object STATE_LOCK=new Object();
    private static long generation;
    private static boolean dispatching;

    private TransivaNetworkMonitor() { }

    public static void install(Context context) {
        if (context == null || installed) return;
        synchronized (TransivaNetworkMonitor.class) {
            if (installed) return;
            Context app = context.getApplicationContext();
            ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            manager=cm;
            callback = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) { update(cm); }
                @Override public void onLost(Network network) { update(cm); }
                @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) { update(cm); }
            };
            try {
                if (Build.VERSION.SDK_INT >= 24) {
                    cm.registerDefaultNetworkCallback(callback);
                } else {
                    NetworkRequest request = new NetworkRequest.Builder()
                            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                            .build();
                    cm.registerNetworkCallback(request, callback);
                }
                installed = true;
            } catch (Throwable ignored) { }
        }
        refresh();
    }

    /** Android can suspend or coalesce callbacks while the process sleeps.
     * A foreground refresh reads the actual default network, not a stale cached OFFLINE.
     * This is a local system query, never an HTTP probe. */
    public static void refresh(Context context) { if(context!=null&&!installed)install(context); refresh(); }
    public static void refresh() {
        ConnectivityManager cm=manager;
        if(cm!=null){LAST_CHECK.set(SystemClock.elapsedRealtime());update(cm);}
    }
    public static State state() {
        // Self-heal any early read before Activity.onResume. Bound offline checks
        // across concurrent workers, even when the network callback is absent.
        if(state==State.OFFLINE){
            long now=SystemClock.elapsedRealtime(),last=LAST_CHECK.get();
            if(now-last>=750L&&LAST_CHECK.compareAndSet(last,now)){
                ConnectivityManager cm=manager;if(cm!=null)update(cm);
            }
        }
        return state;
    }
    public static boolean isOnline() { return state() != State.OFFLINE; }
    public static boolean isValidated() { return state() == State.VALIDATED; }

    public static void addListener(Listener listener) {
        if (listener != null) { LISTENERS.add(listener); listener.onNetworkChanged(state()); }
    }
    public static void removeListener(Listener listener) { if (listener != null) LISTENERS.remove(listener); }

    private static void update(ConnectivityManager cm) {
        synchronized(STATE_LOCK){
            State next=detect(cm); // serialize system query and publication
            if(next==state)return;
            state=next;generation++;
            if(dispatching)return;
            dispatching=true;
        }
        // One ordered dispatcher; never call arbitrary listeners while holding
        // the state lock. Coalesce intermediate transitions during a slow listener.
        for(;;){
            final State next;final long token;
            synchronized(STATE_LOCK){next=state;token=generation;}
            try{
                TransivaCrashReporter.networkStateChanged(next.name().toLowerCase(java.util.Locale.ROOT));
                for(Listener listener:LISTENERS){
                    try{listener.onNetworkChanged(next);}catch(Throwable ignored){}
                }
            }finally{
                synchronized(STATE_LOCK){
                    if(token==generation){dispatching=false;return;}
                }
            }
        }
    }

    private static State detect(ConnectivityManager cm) {
        try {
            Network network = cm.getActiveNetwork();
            if (network == null) return State.OFFLINE;
            NetworkCapabilities caps = cm.getNetworkCapabilities(network);
            if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return State.OFFLINE;
            if (Build.VERSION.SDK_INT >= 23 && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return State.VALIDATED;
            return State.CONNECTED;
        } catch (Throwable ignored) { return State.OFFLINE; }
    }
}
