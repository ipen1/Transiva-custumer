package com.transiva.app;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.json.*;
/** Exact-coordinate preview only. Never authorizes fare or order. */
final class QuantumRouteWarm {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final CustomerLoadingCoordinator work=new CustomerLoadingCoordinator();
    private final Context context;private final String base;
    private Runnable pending;private String lastKey="";private long lastAt=-6000L;private boolean stopped;
    QuantumRouteWarm(Context c,String base){context=c;this.base=base.endsWith("/")?base:base+"/";}
    void schedule(double a,double b,double x,double y,JSONArray stops){
        scheduleInternal(a,b,x,y,stops,false,"send",false);
    }
    void schedulePreview(double a,double b,double x,double y,JSONArray stops,boolean car,String origin){
        scheduleInternal(a,b,x,y,stops,car,origin,true);
    }
    private void scheduleInternal(double a,double b,double x,double y,JSONArray stops,boolean car,String origin,boolean preview){
        if(stopped||!valid(a,b)||!valid(x,y)||stops==null)return;
        cancelPending();
        final String w=stops.toString();
        final String key=(car?"car|":"motor|")+SmartRoutingQuote.key(a,b,x,y,stops);
        if(key.equals(lastKey)&&SystemClock.elapsedRealtime()-lastAt<20000L)return;
        final CustomerTransportSession owner=CustomerTransportSession.capture(context);
        pending=()->{
            pending=null;
            if(stopped||!owner.matches(context))return;
            long now=SystemClock.elapsedRealtime();
            if(now-lastAt<6000L)return;
            lastAt=now;lastKey=key;
            work.execute("route-warm",CustomerLoadingCoordinator.PREFETCH,()->{
                try{owner.check(context);JSONObject data=new JSONObject().put("route_only",true).put("quick_checkout",true)
                    .put("route_preview_v9",preview).put("route_origin",origin).put("service_type",car?"Transcar":"Transbike")
                    .put("pickup_lat",a).put("pickup_lng",b).put("delivery_lat",x).put("delivery_lng",y)
                    .put("waypoints",new JSONArray(w));
                    TransivaHttpRepository.postJson(context,base+"server/"+(preview?"route_preview_v90.php":"ride_payment_quote.php"),data,6000,owner);
                }catch(Exception ignored){}
            },()->{},1500L);
        };
        main.postDelayed(pending,preview?650L:450L);
    }
    void cancelPending(){if(pending!=null){main.removeCallbacks(pending);pending=null;}work.cancel("route-warm");}
    void resume(){stopped=false;}
    void pause(){stopped=true;cancelPending();lastKey="";lastAt=-6000L;}
    void close(){pause();work.destroy();}
    private static boolean valid(double a,double b){return Double.isFinite(a)&&Double.isFinite(b)&&Math.abs(a)<=90&&Math.abs(b)<=180&&!(a==0&&b==0);}
}
