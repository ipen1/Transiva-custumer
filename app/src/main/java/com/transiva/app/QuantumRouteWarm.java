package com.transiva.app;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.json.*;
/** V10 candidate-only warming. Never returns or authorizes a fare or order. */
final class QuantumRouteWarm {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final CustomerLoadingCoordinator work=new CustomerLoadingCoordinator();
    private final Context context;private final String base;
    private Runnable pending;private String lastKey="",activeKey="";
    private long lastAt=-6000L,lastGesture=-2000L;private volatile boolean stopped;
    private final java.util.concurrent.atomic.AtomicLong generation=new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong startedGeneration=new java.util.concurrent.atomic.AtomicLong(-1L);
    private CustomerTransportSession activeOwner;
    QuantumRouteWarm(Context c,String base){context=c;this.base=base.endsWith("/")?base:base+"/";}
    void schedule(double a,double b,double x,double y,JSONArray stops){scheduleInternal(a,b,x,y,stops,false,"send",false);}
    void schedulePreview(double a,double b,double x,double y,JSONArray stops,boolean car,String origin){scheduleInternal(a,b,x,y,stops,car,origin,true);}
    private static String key(double a,double b,double x,double y,JSONArray stops,boolean car){
        return (car?"car|":"motor|")+SmartRoutingQuote.key(a,b,x,y,stops);
    }
    static long debounce(long interval){return interval<800L?650L:interval<1500L?450L:300L;}
    private void scheduleInternal(double a,double b,double x,double y,JSONArray stops,boolean car,String origin,boolean preview){
        if(stopped||!valid(a,b)||!valid(x,y)||stops==null)return;
        cancelPending();
        final String w=stops.toString(),key=key(a,b,x,y,stops,car);
        final long now=SystemClock.elapsedRealtime(),delay=preview?debounce(now-lastGesture):450L;
        lastGesture=now;
        if(key.equals(lastKey)&&now-lastAt<20000L)return;
        final long ticket=generation.get();
        final CustomerTransportSession owner=CustomerTransportSession.capture(context);
        pending=()->{
            pending=null;
            if(stopped||generation.get()!=ticket||!owner.matches(context))return;
            long at=SystemClock.elapsedRealtime();
            if(at-lastAt< (preview?4000L:6000L)||startedGeneration.get()==generation.get())return;
            lastAt=at;lastKey=key;activeKey=key;activeOwner=owner;
            work.execute("route-warm",CustomerLoadingCoordinator.PREFETCH,()->{
                try{
                    owner.check(context);if(stopped||generation.get()!=ticket)return;
                    startedGeneration.set(ticket);
                    JSONObject data=new JSONObject().put("route_only",true).put("quick_checkout",true)
                    .put("route_preview_v9",preview).put("routing_client",100).put("route_origin",origin).put("service_type",car?"Transcar":"Transbike")
                    .put("pickup_lat",a).put("pickup_lng",b).put("delivery_lat",x).put("delivery_lng",y).put("waypoints",new JSONArray(w));
                    if(generation.get()==ticket)TransivaHttpRepository.postJson(context,base+"server/"+(preview?"route_preview_v90.php":"ride_payment_quote.php"),data,6000,owner);
                }catch(Exception ignored){}finally{startedGeneration.compareAndSet(ticket,-1L);}
            },()->{},1500L);
        };
        main.postDelayed(pending,delay);
    }
    void handoff(double a,double b,double x,double y,JSONArray stops,boolean car){
        // A pending/queued preview cannot delay checkout. Keep only matching in-flight work.
        if(stops!=null&&activeOwner!=null&&activeOwner.matches(context)&&startedGeneration.get()==generation.get()
                &&activeKey.equals(key(a,b,x,y,stops,car))&&pending==null)return;
        cancelPending();
    }
    void cancelPending(){generation.incrementAndGet();if(pending!=null){main.removeCallbacks(pending);pending=null;}work.cancel("route-warm");activeKey="";activeOwner=null;}
    void resume(){stopped=false;}
    void pause(){stopped=true;cancelPending();lastKey="";lastAt=-6000L;lastGesture=-2000L;}
    void close(){pause();work.destroy();}
    private static boolean valid(double a,double b){return Double.isFinite(a)&&Double.isFinite(b)&&Math.abs(a)<=90&&Math.abs(b)<=180&&!(a==0&&b==0);}
}
