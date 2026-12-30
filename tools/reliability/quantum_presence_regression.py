"""JVM fixture for V11 regional card, viewport, anonymous cells and route-only prefetch."""
import os, shutil, subprocess, tempfile
from pathlib import Path
root=Path(__file__).resolve().parents[2]
app=root/'app/src/main/java/com/transiva/app'
jar=Path(os.environ.get('JSON_JAR',str(root/'tools/reliability/vendor/json-20240303.jar'))).resolve()
stubs={
'android/content/Context.java':'package android.content;public class Context {}',
'android/os/Looper.java':'package android.os;public class Looper{public static Looper getMainLooper(){return new Looper();}}',
'android/os/SystemClock.java':'package android.os;public class SystemClock{public static long now=10000;public static long elapsedRealtime(){return now;}}',
'android/os/Handler.java':'''package android.os;import java.util.*;public class Handler{
 static class Task{Runnable r;long time;Task(Runnable r,long t){this.r=r;time=t;}}
 final static List<Task> q=new ArrayList<>();public Handler(Looper l){}
 public boolean post(Runnable r){return postDelayed(r,0);}
 public boolean postDelayed(Runnable r,long d){q.add(new Task(r,SystemClock.now+d));return true;}
 public void removeCallbacks(Runnable r){q.removeIf(t->t.r==r);}
 public static void advance(long ms){SystemClock.now+=ms;for(int i=0;i<100;i++){Task next=null;for(Task t:q)if(t.time<=SystemClock.now){next=t;break;}if(next==null)return;q.remove(next);next.r.run();}throw new AssertionError("loop");}
}''',
'com/transiva/app/Adapters.java':'''package com.transiva.app;import android.content.Context;import org.json.*;import java.util.*;
class TransivaGoogleMapView{
 static class RideDriverFrame{String key,name;double lat,lng;RideDriverFrame(String k,double a,double b,double x,String n,boolean c){key=k;lat=a;lng=b;name=n;}}
 List<RideDriverFrame> frames=new ArrayList<>();Runnable camera;String view="&south=-1&west=120&north=0&east=121";boolean isReady(){return true;}
 String presenceViewportQuery(){return view;}void setPresenceCameraListener(Runnable r){camera=r;}void setRideDriverFrames(List<RideDriverFrame> f){frames=f;}
}
class CustomerTransportSession{static boolean valid=true;static CustomerTransportSession capture(Context c){return new CustomerTransportSession();}boolean matches(Context c){return valid;}
 void check(Context c)throws InterruptedException{if(!valid)throw new InterruptedException();}static void bind(CustomerTransportSession owner){}static void clearOwner(){}
}
// Deterministic scheduling fixture: mirror both production overloads and record queue policy.
class CustomerLoadingCoordinator{
 static final int OPTIONAL=2,PREFETCH=3;static long lastQueueMs;static int lastPriority,cancels;static String lastKey;
 java.util.concurrent.Future<?> execute(String k,int p,Runnable r,Runnable f){return execute(k,p,r,f,30000L);}
 java.util.concurrent.Future<?> execute(String k,int p,Runnable r,Runnable f,long maxQueueMs){
  lastKey=k;lastPriority=p;lastQueueMs=maxQueueMs;
  java.util.concurrent.FutureTask<Void> task=new java.util.concurrent.FutureTask<>(r,null);task.run();return task;
 }
 void cancel(String k){cancels++;}void destroy(){}
}
class SmartRoutingQuote{static String key(double a,double b,double x,double y,JSONArray z){return a+"|"+b+"|"+x+"|"+y+"|"+z;}}
class TransivaHttpRepository{static JSONObject next,posted;static String url,postUrl;static int calls,posts;static Runnable onPost;
 static JSONObject getJsonWithin(Context c,String u,int t){calls++;url=u;return next;}
 static JSONObject postJson(Context c,String u,JSONObject b,int t,CustomerTransportSession s){posts++;postUrl=u;posted=b;if(onPost!=null)onPost.run();return new JSONObject();}
}
''',
'com/transiva/app/QuantumProbe.java':'''package com.transiva.app;import android.content.Context;import android.os.Handler;import org.json.*;
public class QuantumProbe{
 static String label;static int kind;
 static void check(boolean b,String what){if(!b)throw new AssertionError(what);System.out.println("PASS "+what);}
 static JSONObject response(int online,int available,JSONArray arr){return new JSONObject().put("success",true).put("presence_version",110).put("availability_known",true).put("online_total",online).put("available_total",available).put("drivers",arr);}
 public static void main(String[] args){
  Context c=new Context();TransivaGoogleMapView map=new TransivaGoogleMapView();
  TransivaHttpRepository.next=response(2,2,new JSONArray());
  QuantumPresenceController p=new QuantumPresenceController(c,map,"https://example.invalid/",()->new double[]{-.9,120.2},()->false,(s,k)->{label=s;kind=k;});
  p.start();Handler.advance(500);
  check(kind==1&&label.startsWith("2 driver")&&map.frames.isEmpty(),"regional availability independent of visible markers");
  JSONArray cells=new JSONArray().put(new JSONObject().put("latitude",-.9).put("longitude",120.2).put("count",1).put("fresh_count",0).put("approximate",true));
  TransivaHttpRepository.next=response(1,0,cells);map.view="&south=-1.1&west=120.1&north=-.8&east=120.3";map.camera.run();Handler.advance(3500);
  check(kind==2&&label.contains("online")&&map.frames.size()==1&&map.frames.get(0).name.contains("lokasi terakhir"),"background online marker remains approximate; not falsely idle");
  check(TransivaHttpRepository.url.contains("west=120.1")&&!TransivaHttpRepository.url.contains("radius_km"),"viewport not pickup radius");
  TransivaHttpRepository.next=new JSONObject().put("success",false);Handler.advance(46000);
  check(kind==2&&label.contains("belum terverifikasi")&&map.frames.isEmpty(),"failure does not claim no drivers");
  int old=TransivaHttpRepository.calls;p.stop();Handler.advance(30000);
  check(old==TransivaHttpRepository.calls&&map.camera==null,"pause stops polling and detaches map listener");
  p.close();
  QuantumRouteWarm warm=new QuantumRouteWarm(c,"https://example.invalid/");
  warm.schedule(-.9,120.2,-.91,120.21,new JSONArray());Handler.advance(600);
  check(TransivaHttpRepository.posts==1&&TransivaHttpRepository.posted.optBoolean("route_only")&&!TransivaHttpRepository.posted.has("price"),"prefetch is route only");
  warm.pause();warm.schedule(-.9,120.2,-.92,120.21,new JSONArray());Handler.advance(1000);
  check(TransivaHttpRepository.posts==1,"paused screen cannot warm");
  check(CustomerLoadingCoordinator.lastQueueMs==1500L&&CustomerLoadingCoordinator.lastPriority==CustomerLoadingCoordinator.PREFETCH&&"route-warm".equals(CustomerLoadingCoordinator.lastKey),"route warm uses bounded prefetch lane");
  check(TransivaHttpRepository.postUrl.endsWith("/ride_payment_quote.php"),"legacy send warm keeps existing endpoint");
  warm.resume();
  warm.schedulePreview(-.9,120.2,-.92,120.21,new JSONArray(),true,"manual");Handler.advance(299);
  check(TransivaHttpRepository.posts==1,"preview waits for gesture debounce");
  Handler.advance(1);
  check(TransivaHttpRepository.posts==2&&TransivaHttpRepository.postUrl.endsWith("/route_preview_v90.php"),"manual preview uses dedicated endpoint");
  check(TransivaHttpRepository.posted.optBoolean("route_only")&&TransivaHttpRepository.posted.optBoolean("route_preview_v9")&&"manual".equals(TransivaHttpRepository.posted.optString("route_origin"))&&"Transcar".equals(TransivaHttpRepository.posted.optString("service_type"))&&!TransivaHttpRepository.posted.has("price"),"preview carries service and origin but no fare");
  warm.schedulePreview(-.9,120.2,-.92,120.21,new JSONArray(),true,"manual");Handler.advance(7000);
  check(TransivaHttpRepository.posts==2,"duplicate exact preview suppressed");
  warm.schedulePreview(-.9,120.2,-.93,120.21,new JSONArray(),false,"manual");warm.cancelPending();Handler.advance(1000);
  check(TransivaHttpRepository.posts==2,"cancelled gesture does not issue preview");
  warm.schedulePreview(-.9,120.2,-.93,120.21,new JSONArray(),false,"manual");CustomerTransportSession.valid=false;Handler.advance(1000);
  check(TransivaHttpRepository.posts==2,"stale session does not issue preview");CustomerTransportSession.valid=true;
  warm.resume();
  check(QuantumRouteWarm.debounce(300)==650&&QuantumRouteWarm.debounce(900)==450&&QuantumRouteWarm.debounce(2000)==300,"adaptive gesture debounce bounds");
  warm.schedulePreview(-.9,120.2,-.94,120.21,new JSONArray(),false,"gps");
  warm.handoff(-.9,120.2,-.94,120.21,new JSONArray(),false);Handler.advance(1000);
  check(TransivaHttpRepository.posts==2,"checkout cancels pending preview without blocking");
  warm.schedulePreview(-.9,120.2,-.95,120.21,new JSONArray(),false,"gps");Handler.advance(1000);
  check(TransivaHttpRepository.posts==3&&"gps".equals(TransivaHttpRepository.posted.optString("route_origin"))&&TransivaHttpRepository.posted.optInt("routing_client")==100,"GPS and manual share candidate endpoint");
  Handler.advance(6500);
  TransivaHttpRepository.onPost=()->{
   int before=CustomerLoadingCoordinator.cancels;
   warm.handoff(-.9,120.2,-.96,120.21,new JSONArray(),false);
   check(CustomerLoadingCoordinator.cancels==before,"matching running preview survives checkout handoff");
   warm.handoff(-.9,120.2,-.97,120.21,new JSONArray(),false);
   check(CustomerLoadingCoordinator.cancels==before+1,"mismatched running preview cancelled");
  };
  warm.schedulePreview(-.9,120.2,-.96,120.21,new JSONArray(),false,"manual");Handler.advance(1000);
  check(TransivaHttpRepository.posts==4,"handoff fixture issued one preview");
  TransivaHttpRepository.onPost=null;
  warm.close();
 }
}'''
}
with tempfile.TemporaryDirectory() as tmp:
 p=Path(tmp)
 for name,src in stubs.items():
  q=p/name;q.parent.mkdir(parents=True,exist_ok=True);q.write_text(src)
 for name in ('QuantumPresenceController','QuantumRouteWarm'):
  q=p/'com/transiva/app'/f'{name}.java';q.write_text((app/f'{name}.java').read_text())
 compiler=[os.environ['JAVAC_BIN']] if os.environ.get('JAVAC_BIN') else (['javac'] if shutil.which('javac') else ['java','--module','jdk.compiler/com.sun.tools.javac.Main'])
 subprocess.run(compiler+['-cp',str(jar),'-d',str(p/'classes'),*map(str,p.rglob('*.java'))],check=True)
 # Java 8 lambda syntax is desugared by Android, but java.util.function.Supplier
 # is not available on the Direct APK minimum API 23. Inspect compiled bytecode
 # (including nested interfaces), not merely source text or JVM execution.
 for compiled in (p/'classes/com/transiva/app').glob('QuantumPresenceController*.class'):
  if b'java/util/function/' in compiled.read_bytes():
   raise AssertionError('API 23 incompatible functional-interface reference: '+compiled.name)
 print('PASS API 23 presence callbacks use app-owned interfaces')
 subprocess.run(['java','-cp',str(p/'classes')+os.pathsep+str(jar),'com.transiva.app.QuantumProbe'],check=True)
