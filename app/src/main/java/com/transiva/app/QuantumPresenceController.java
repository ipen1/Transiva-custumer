package com.transiva.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Separate regional supply from visible, anonymized driver cells. No booking or dispatch writes. */
final class QuantumPresenceController {
    // App-owned SAM interfaces keep Direct APK compatible with Android API 23.
    // java.util.function.Supplier#get is only available on API 24+.
    @FunctionalInterface interface PickupSource { double[] get(); }
    @FunctionalInterface interface VehicleSource { boolean get(); }
    interface Callback {void status(String label,int kind);}
    private final Context context;
    private final TransivaGoogleMapView map;
    private final String base;
    private final PickupSource pickup;
    private final VehicleSource car;
    private final Callback callback;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final CustomerLoadingCoordinator queue=new CustomerLoadingCoordinator();
    private final Runnable poll=this::load;
    private boolean active,closed;
    private long generation,lastRequest,successAt;
    private String lastKey="";
    private CustomerTransportSession owner;
    QuantumPresenceController(Context c,TransivaGoogleMapView m,String url,PickupSource p,VehicleSource v,Callback cb){
        context=c;map=m;base=url;pickup=p;car=v;callback=cb;
    }
    void start(){
        if(closed)return;
        if(!active){
            active=true;owner=CustomerTransportSession.capture(context);lastKey="";successAt=0;
            map.setPresenceCameraListener(this::refresh);
        }
        refresh();
    }
    void refresh(){
        if(!active||closed)return;
        handler.removeCallbacks(poll);
        long delay=Math.max(350,3000-(SystemClock.elapsedRealtime()-lastRequest));
        handler.postDelayed(poll,delay);
    }
    void stop(){
        active=false;generation++;queue.cancel("driver-presence");handler.removeCallbacks(poll);
        map.setPresenceCameraListener(null);map.setRideDriverFrames(new ArrayList<>());
        lastKey="";successAt=0;lastRequest=0;
    }
    void close(){stop();closed=true;queue.destroy();}
    private String query(double[] p,boolean isCar){
        return String.format(Locale.US,"?lat=%.7f&lng=%.7f&type=%s",p[0],p[1],isCar?"car":"bike")+map.presenceViewportQuery();
    }
    private void load(){
        if(!active||closed)return;
        handler.removeCallbacks(poll);handler.postDelayed(poll,15000);
        if(owner==null||!owner.matches(context)){stop();return;}
        if(!map.isReady())return;
        double[] p=pickup.get();
        if(p==null||p.length!=2||!Double.isFinite(p[0])||!Double.isFinite(p[1])||Math.abs(p[0])>90||Math.abs(p[1])>180||(p[0]==0&&p[1]==0))return;
        final boolean isCar=car.get();final String key=query(p,isCar);
        long now=SystemClock.elapsedRealtime();
        if(key.equals(lastKey)&&now-lastRequest<12000)return;
        // Never let panning repeatedly cancel a request before it has a chance to finish.
        if(now-lastRequest<3000){refresh();return;}
        lastRequest=now;lastKey=key;final long request=++generation;final CustomerTransportSession session=owner;
        if(successAt==0||now-successAt>45000)callback.status("Memeriksa driver online",2);
        Runnable failed=()->handler.post(()->{
            if(!active||closed||request!=generation||!session.matches(context))return;
            if(successAt==0||SystemClock.elapsedRealtime()-successAt>45000){
                map.setRideDriverFrames(new ArrayList<>());callback.status("Status driver belum terverifikasi",2);
            }
        });
        queue.execute("driver-presence",CustomerLoadingCoordinator.OPTIONAL,()->{
            try{
                session.check(context);CustomerTransportSession.bind(session);
                JSONObject r=TransivaHttpRepository.getJsonWithin(context,base+"server/customer_driver_presence_v110.php"+key,7000);
                session.check(context);
                if(!r.optBoolean("success")||r.optInt("presence_version")!=110||r.optJSONArray("drivers")==null){failed.run();return;}
                List<TransivaGoogleMapView.RideDriverFrame> frames=parse(r.optJSONArray("drivers"),isCar);
                handler.post(()->{
                    if(!active||closed||request!=generation||!session.matches(context))return;
                    double[] current=pickup.get();
                    if(current==null||current.length!=2||Math.abs(p[0]-current[0])>0.000001||Math.abs(p[1]-current[1])>0.000001||isCar!=car.get())return;
                    successAt=SystemClock.elapsedRealtime();
                    if(query(current,isCar).equals(key))map.setRideDriverFrames(frames);
                    else refresh();
                    if(!r.optBoolean("availability_known"))callback.status("Regional driver belum terverifikasi",2);
                    else if(r.optInt("available_total")>0)callback.status(r.optInt("available_total")+" driver tersedia di regional",1);
                    else if(r.optInt("online_total")>0)callback.status(r.optInt("online_total")+" driver online · belum siap menerima",2);
                    else callback.status("Belum ada driver online di regional",0);
                });
            }catch(Exception ex){failed.run();}
            finally{CustomerTransportSession.clearOwner();}
        },failed);
    }
    private static List<TransivaGoogleMapView.RideDriverFrame> parse(JSONArray data,boolean car){
        List<TransivaGoogleMapView.RideDriverFrame> frames=new ArrayList<>();
        for(int i=0;i<data.length()&&frames.size()<180;i++){
            JSONObject d=data.optJSONObject(i);if(d==null||!d.optBoolean("approximate"))continue;
            double a=d.optDouble("latitude",Double.NaN),b=d.optDouble("longitude",Double.NaN);
            int count=d.optInt("count");if(!Double.isFinite(a)||!Double.isFinite(b)||Math.abs(a)>90||Math.abs(b)>180||count<1)continue;
            String key=String.format(Locale.US,"presence:%s:%.3f:%.3f",car?"car":"bike",a,b);
            String title="Driver online ("+count+") · "+(d.optInt("fresh_count")>0?"lokasi perkiraan":"lokasi terakhir");
            frames.add(new TransivaGoogleMapView.RideDriverFrame(key,a,b,0,title,car));
        }
        return frames;
    }
}
