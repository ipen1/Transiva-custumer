package com.transiva.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.Future;
import org.json.JSONObject;

/** One process-wide health probe, subscribed only by visible navigation indicators. Main-thread API. */
final class CustomerServerConnectionMonitor {
    interface Listener { void onStatus(String color, String message); }
    private static final CustomerServerConnectionMonitor INSTANCE = new CustomerServerConnectionMonitor();
    static CustomerServerConnectionMonitor shared() { return INSTANCE; }
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<Listener> listeners = new LinkedHashSet<>();
    private final Object lock = new Object();
    private volatile long generation;
    private volatile boolean active;
    private HttpURLConnection connection;
    private Future<?> request;
    private boolean busy;
    private long completedAt, startedAt;
    private boolean hasResult;
    private boolean healthy;
    private int failures;
    private boolean skippedDedicatedProbe;

    private String color="#3B82F6", message="Menghubungkan ke server Transiva";
    private boolean dashboardDeferred;
    void dashboardDeferred(boolean value){dashboardDeferred=value;notifyListeners();}
    boolean isDashboardDeferred(){return dashboardDeferred;}
    private String visibleColor(){return dashboardDeferred&&TransivaNetworkMonitor.isOnline()?"#FBBF24":color;}
    private String visibleMessage(){return dashboardDeferred&&TransivaNetworkMonitor.isOnline()?"Server sibuk":message;}
    private void notifyListeners(){for(Listener listener:new LinkedHashSet<>(listeners))listener.onStatus(visibleColor(),visibleMessage());}
    private TransivaNetworkMonitor.State previous;
    private final Runnable poll=this::check;
    private final Runnable deadline=() -> { if (active && busy) { cancel(); complete(generation, false, true); } };
    private final TransivaNetworkMonitor.Listener networkListener=state -> main.post(() -> {
        if (!active) return;
        if(state!=TransivaNetworkMonitor.state())return; // stale posted callback
        TransivaNetworkMonitor.State old=previous; previous=state;
        if (state == TransivaNetworkMonitor.State.OFFLINE) {
            cancel(); main.removeCallbacks(poll); hasResult=false; skippedDedicatedProbe=false;SmartTrafficV103.clearDbProof();
            offline();
        } else if (old == TransivaNetworkMonitor.State.OFFLINE) { hasResult=false; check(); }
    });
    void subscribe(Context context, Listener listener) {
        if (!listeners.add(listener)) return;
        listener.onStatus(visibleColor(), visibleMessage());
        if (active) return;
        active=true;
        TransivaNetworkMonitor.refresh(context.getApplicationContext());
        previous=TransivaNetworkMonitor.state(); TransivaNetworkMonitor.addListener(networkListener);
        if (!TransivaNetworkMonitor.isOnline()) {
            offline();return;
        }
        long age=SystemClock.elapsedRealtime()-completedAt;
        long ttl=healthy?30000L:Math.min(30000L,2000L*(1L<<failures));
        if (hasResult && age>=0 && age<ttl) {
            publish(healthy?"#22C55E":failures<3?"#FBBF24":"#EF4444",healthy?"Terhubung • pemeriksaan server/database terakhir berhasil":failures<3?"Server sedang diperiksa • mencoba kembali":"Terputus • server belum dapat dihubungi");
            main.postDelayed(poll,ttl-age);
        }
        else check();
    }
    void unsubscribe(Listener listener) {
        listeners.remove(listener);
        if (!listeners.isEmpty()) return;
        active=false; TransivaNetworkMonitor.removeListener(networkListener);
        main.removeCallbacks(poll); cancel();
    }
    void refresh() {
        if(!active)return;
        TransivaNetworkMonitor.refresh();
        if(busy&&SystemClock.elapsedRealtime()-startedAt>=16000L)cancel();
        if(!busy){SmartTrafficV103.clearDbProof();hasResult=false;check();}
    }
    private void offline(){
        hasResult=false;healthy=false;skippedDedicatedProbe=false;
        publish("#94A3B8","Tidak ada jaringan internet");
        // A local recheck only; no HTTP work while genuinely offline.
        main.removeCallbacks(poll);if(active)main.postDelayed(poll,3000L);
    }
    private void check() {
        if (!active || busy) return;
        main.removeCallbacks(poll);
        TransivaNetworkMonitor.refresh();
        if(SmartTrafficV103.endpointRemaining("customer_connection_status.php")>0&&TransivaNetworkMonitor.isOnline()){publish("#FBBF24","Server sibuk • menunggu pemulihan");main.postDelayed(poll,Math.max(500L,SmartTrafficV103.endpointRemaining("customer_connection_status.php")));return;}
        if (!TransivaNetworkMonitor.isOnline()) { offline();return; }
        // One recent authenticated tracking DB response may replace one routine
        // health read. Initial, manual, offline and recovery probes stay dedicated.
        if(hasResult&&healthy&&failures==0&&!skippedDedicatedProbe&&SmartTrafficV103.consumeRecentDbProof()){
            skippedDedicatedProbe=true;completedAt=SystemClock.elapsedRealtime();
            publish("#22C55E","Terhubung • tracking terakhir berhasil mengakses database");
            main.postDelayed(poll,30000L);return;
        }
        skippedDedicatedProbe=false;SmartTrafficV103.clearDbProof();
        busy=true;startedAt=SystemClock.elapsedRealtime(); final long token=++generation;
        if(!healthy&&failures==0)publish("#3B82F6", "Menghubungkan ke server Transiva");
        main.postDelayed(deadline,16000L);
        request=TransivaNetworkExecutor.executeHealth(() -> {
            boolean result=false; boolean overloaded=false; HttpURLConnection candidate=null;
            try {
                candidate=(HttpURLConnection)new URL("https://transiva.my.id/server/customer_connection_status.php").openConnection();
                candidate.setConnectTimeout(7000); candidate.setReadTimeout(7000);
                candidate.setInstanceFollowRedirects(false); candidate.setUseCaches(false);
                candidate.setRequestProperty("Accept","application/json"); candidate.setRequestProperty("Cache-Control","no-cache, no-store");
                synchronized(lock) { if(!active||token!=generation)return; connection=candidate; }
                int status=candidate.getResponseCode();
                SmartTrafficV103.observe(candidate,status,0,"","customer_connection_status.php");
                overloaded=(status==503||status==429);
                if(status==200) {
                    JSONObject response=new JSONObject(BoundedResponseReader.read(candidate.getInputStream(),4096,5000));
                    result=response.optBoolean("success",false)&&"transiva-customer-connection".equals(response.optString("service"));
                    if(result)SmartTrafficV103.recovered("customer_connection_status.php");
                }
            } catch(Exception ignored) { }
            finally { if(candidate!=null)candidate.disconnect(); synchronized(lock){if(connection==candidate)connection=null;} }
            final boolean value=result,busyServer=overloaded; main.post(() -> {if(busyServer)completeBusy(token);else complete(token,value,false);});
        }, () -> main.post(() -> complete(token,false,false)));
    }
    private void completeBusy(long token) {
        if(!active||token!=generation||!busy)return;
        busy=false;request=null;main.removeCallbacks(deadline);
        // Reachable HTTP server, but database/traffic unavailable; do not mark healthy.
        hasResult=false;healthy=false;
        publish("#FBBF24","Server sibuk • menunggu pemulihan");
        main.postDelayed(poll,SmartTrafficV103.recoveryInterval("customer_connection_status.php",2000L));
    }
    private void complete(long token, boolean result, boolean timedOut) {
        if(!active||token!=generation||(!busy&&!timedOut))return;
        busy=false; request=null; main.removeCallbacks(deadline);
        hasResult=true; healthy=result; completedAt=SystemClock.elapsedRealtime();
        failures=result?0:Math.min(5,failures+1);
        publish(result?"#22C55E":failures<3?"#FBBF24":"#EF4444",result?"Terhubung • pemeriksaan server/database terakhir berhasil":failures<3?"Server sedang diperiksa • mencoba kembali":"Terputus • server belum dapat dihubungi");
        main.postDelayed(poll,result?30000L:Math.min(10000L,1000L*(1L<<failures)));
    }
    private void cancel() {
        ++generation; busy=false; main.removeCallbacks(deadline);
        Future<?> pending=request; request=null; if(pending!=null)pending.cancel(true);
        HttpURLConnection old;
        synchronized(lock){old=connection;connection=null;}
        CustomerReadDeadline.disconnectAsync(old);
    }
    private void publish(String nextColor,String nextMessage) {
        color=nextColor; message=nextMessage;
        notifyListeners();
    }
}
