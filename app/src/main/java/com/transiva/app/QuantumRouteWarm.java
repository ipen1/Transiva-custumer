package com.transiva.app;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.json.*;
/** Speculative exact-coordinate, route-only warming. Never issues a fare or creates an order. */
final class QuantumRouteWarm {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final CustomerLoadingCoordinator work=new CustomerLoadingCoordinator();
    private final Context context;private final String base;
    private Runnable pending;private String lastKey="";private long lastAt;private boolean stopped;
    QuantumRouteWarm(Context c,String base){context=c;base=base.endsWith("/")?base:base+"/";this.base=base;}
    void schedule(double a,double b,double x,double y,JSONArray stops){
        if(stopped||!valid(a,b)||!valid(x,y))return;
        if(pending!=null)main.removeCallbacks(pending);
        final String w=stops.toString();
        final String key=SmartRoutingQuote.key(a,b,x,y,stops);
        if(key.equals(lastKey)&&SystemClock.elapsedRealtime()-lastAt<20000)return;
        final CustomerTransportSession owner=CustomerTransportSession.capture(context);
        pending=()->{
            if(stopped||!owner.matches(context))return;
            long now=SystemClock.elapsedRealtime();
            if(now-lastAt<5000)return;
            lastAt=now;lastKey=key;
            work.execute("route-warm",CustomerLoadingCoordinator.PREFETCH,()->{
                try{owner.check(context);JSONObject data=new JSONObject().put("route_only",true).put("quick_checkout",true)
                    .put("service_type","Transbike").put("pickup_lat",a).put("pickup_lng",b)
                    .put("delivery_lat",x).put("delivery_lng",y).put("waypoints",new JSONArray(w));
                    TransivaHttpRepository.postJson(context,base+"server/ride_payment_quote.php",data,8000,owner);
                }catch(Exception ignored){}
            },()->{});
        };
        main.postDelayed(pending,450);
    }
    void resume(){stopped=false;}
    void pause(){stopped=true;if(pending!=null)main.removeCallbacks(pending);work.cancel("route-warm");lastKey="";lastAt=0;}
    void close(){pause();work.destroy();}
    private static boolean valid(double a,double b){return Double.isFinite(a)&&Double.isFinite(b)&&Math.abs(a)<=90&&Math.abs(b)<=180&&!(a==0&&b==0);}
}
