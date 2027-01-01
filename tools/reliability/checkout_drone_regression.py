#!/usr/bin/env python3
"""Compile real checkout presentation classes against deterministic Maps/Android collaborators.
No SDK/device/renderer required; tests sequence, exact geometry, thin glint and cleanup.
"""
from pathlib import Path
import os, subprocess, tempfile
root=Path(__file__).resolve().parents[2]
app=root/'app/src/main/java/com/transiva/app'
m='com.google.android.gms.maps.model.'
files={
'android/os/SystemClock.java':'package android.os;public class SystemClock{public static long now=100000;public static long elapsedRealtime(){return now;}}',
'android/animation/Animator.java':'package android.animation;public class Animator{}',
'android/animation/AnimatorListenerAdapter.java':'package android.animation;public class AnimatorListenerAdapter{public void onAnimationEnd(Animator a){}}',
'android/view/animation/LinearInterpolator.java':'package android.view.animation;public class LinearInterpolator{}',
'android/animation/ValueAnimator.java':'''package android.animation;import java.util.*;public class ValueAnimator extends Animator{
public static final int INFINITE=-1;public static final List<ValueAnimator> created=new ArrayList<>();public boolean cancelled,started;public long duration;public int repeat;float from,to,value;public interface Update{void onAnimationUpdate(ValueAnimator a);}Update update;AnimatorListenerAdapter listener;
public static ValueAnimator ofFloat(float...v){ValueAnimator a=new ValueAnimator();a.from=v[0];a.to=v[v.length-1];created.add(a);return a;}public void setDuration(long d){duration=d;}public void setRepeatCount(int n){repeat=n;}public void setInterpolator(Object i){}public void addUpdateListener(Update u){update=u;}public void addListener(AnimatorListenerAdapter l){listener=l;}public Object getAnimatedValue(){return value;}public void start(){started=true;step(0);}public void step(float f){if(cancelled)return;android.os.SystemClock.now+=60;value=from+(to-from)*f;if(update!=null)update.onAnimationUpdate(this);}public void finish(){step(1);if(!cancelled&&listener!=null)listener.onAnimationEnd(this);}public void cancel(){cancelled=true;if(listener!=null)listener.onAnimationEnd(this);}}''',
'android/location/Location.java':'package android.location;public class Location{public static void distanceBetween(double a,double b,double c,double d,float[] out){out[0]=(float)(111000*Math.hypot(c-a,d-b));}}',
'com/google/android/gms/maps/model/LatLng.java':'package '+m[:-1]+';public class LatLng{public final double latitude,longitude;public LatLng(double a,double b){latitude=a;longitude=b;}public boolean equals(Object o){return o instanceof LatLng p&&p.latitude==latitude&&p.longitude==longitude;}public int hashCode(){return 0;}}',
'com/google/android/gms/maps/model/Marker.java':'package '+m[:-1]+';public class Marker{public final LatLng original;public Marker(LatLng a){original=a;}public LatLng getPosition(){return original;}}',
'com/google/android/gms/maps/model/ButtCap.java':'package '+m[:-1]+';public class ButtCap{}',
'com/google/android/gms/maps/model/JointType.java':'package '+m[:-1]+';public class JointType{public static final int ROUND=2;}',
'com/google/android/gms/maps/model/PolylineOptions.java':'package '+m[:-1]+';public class PolylineOptions{public float w;public Object first,last;public PolylineOptions width(float x){w=x;return this;}public PolylineOptions color(int x){return this;}public PolylineOptions zIndex(float x){return this;}public PolylineOptions jointType(int x){return this;}public PolylineOptions startCap(Object x){first=x;return this;}public PolylineOptions endCap(Object x){last=x;return this;}}',
'com/google/android/gms/maps/model/Polyline.java':'package '+m[:-1]+';import java.util.*;public class Polyline{public List<LatLng> points=new ArrayList<>();public boolean removed,visible=true;public int color;public float width;public void setPoints(List<LatLng> p){points=new ArrayList<>(p);}public void setColor(int c){color=c;}public void setVisible(boolean b){visible=b;}public void remove(){removed=true;}}',
'com/google/android/gms/maps/model/CircleOptions.java':'package '+m[:-1]+';public class CircleOptions{public LatLng center;public CircleOptions center(LatLng p){center=p;return this;}public CircleOptions radius(double x){return this;}public CircleOptions fillColor(int c){return this;}public CircleOptions strokeColor(int c){return this;}public CircleOptions strokeWidth(float f){return this;}public CircleOptions zIndex(float f){return this;}public CircleOptions visible(boolean b){return this;}}',
'com/google/android/gms/maps/model/Circle.java':'package '+m[:-1]+';public class Circle{public LatLng center;public int pulses;public boolean visible,removed;public void setCenter(LatLng p){center=p;}public void setRadius(double x){}public void setStrokeColor(int c){if((c>>>24)>0)pulses++;}public void setVisible(boolean b){visible=b;}public boolean isVisible(){return visible;}public void remove(){removed=true;}}',
'com/google/android/gms/maps/model/CameraPosition.java':'package '+m[:-1]+';public class CameraPosition{public LatLng target=new LatLng(0,0);public float zoom=14,bearing,tilt;public static class Builder{CameraPosition p=new CameraPosition();public Builder(CameraPosition a){p.target=a.target;p.zoom=a.zoom;p.bearing=a.bearing;p.tilt=a.tilt;}public Builder target(LatLng a){p.target=a;return this;}public Builder zoom(float f){p.zoom=f;return this;}public Builder bearing(float f){p.bearing=f;return this;}public Builder tilt(float f){p.tilt=f;return this;}public CameraPosition build(){return p;}}}',
'com/google/android/gms/maps/CameraUpdate.java':'package com.google.android.gms.maps;public class CameraUpdate{public com.google.android.gms.maps.model.CameraPosition pose;public CameraUpdate(com.google.android.gms.maps.model.CameraPosition p){pose=p;}}',
'com/google/android/gms/maps/CameraUpdateFactory.java':'package com.google.android.gms.maps;public class CameraUpdateFactory{public static CameraUpdate newCameraPosition(com.google.android.gms.maps.model.CameraPosition p){return new CameraUpdate(p);}}',
'com/google/android/gms/maps/GoogleMap.java':'''package com.google.android.gms.maps;import java.util.*;import com.google.android.gms.maps.model.*;public class GoogleMap{public interface CancelableCallback{void onFinish();void onCancel();}public CameraPosition pose=new CameraPosition();public CameraUpdate pending;public CancelableCallback callback;public List<CameraUpdate> cameras=new ArrayList<>();public List<Circle> circles=new ArrayList<>();public List<Polyline> lines=new ArrayList<>();public List<PolylineOptions> options=new ArrayList<>();
public CameraPosition getCameraPosition(){return pose;}public float getMinZoomLevel(){return 2;}public void animateCamera(CameraUpdate u,int ms,CancelableCallback c){pending=u;callback=c;cameras.add(u);}public void finishCamera(){CancelableCallback c=callback;pose=pending.pose;callback=null;pending=null;c.onFinish();}public Circle addCircle(CircleOptions o){Circle c=new Circle();c.center=o.center;circles.add(c);return c;}public Polyline addPolyline(PolylineOptions o){Polyline p=new Polyline();p.width=o.w;options.add(o);lines.add(p);return p;}}''',
'com/transiva/app/DroneProbe.java':'''package com.transiva.app;import java.util.*;import android.animation.*;import com.google.android.gms.maps.*;import com.google.android.gms.maps.model.*;class DroneProbe{
static int checks;static void check(boolean v,String name){if(!v)throw new AssertionError(name);System.out.println("PASS "+name);checks++;}
public static void main(String[] args){
 List<LatLng> path=List.of(new LatLng(-3,120),new LatLng(-3,120.01),new LatLng(-3,120.02),new LatLng(-3,120.03),new LatLng(-3,120.04));List<Marker> pins=List.of(new Marker(path.get(0)),new Marker(path.get(2)),new Marker(path.get(4)));
 GoogleMap map=new GoogleMap();RoutePreparationView prepare=new RoutePreparationView(map,pins,1f);prepare.start();ValueAnimator prep=ValueAnimator.created.get(0);prep.step(.4f);
 check(map.circles.size()==3&&map.circles.get(1).center.equals(path.get(2)),"waiting pulse is on actual markers only");
 check(map.lines.isEmpty(),"waiting animation never draws a fake route");prepare.stop();check(map.circles.stream().allMatch(c->c.removed)&&prep.cancelled,"waiting cleanup");
 map=new GoogleMap();Polyline route=new Polyline(),caseLine=new Polyline();int[] done={0};
 CheckoutRouteAnimation anim=new CheckoutRouteAnimation(map,route,caseLine,path,pins,List.of(2),1f,new CameraUpdate(map.pose),()->done[0]++);
 anim.start();ValueAnimator reveal=ValueAnimator.created.get(1);
 check(route.points.size()==1&&map.circles.size()==6,"marker pulses precede drawing");reveal.step(.09f);
 check(map.circles.get(0).pulses>0&&map.circles.get(2).pulses>0,"initial pickup and waypoint pulse");
 map.finishCamera();check(map.pending.pose.tilt==34f&&map.pending.pose.bearing>300,"camera automatically lifts into drone view");
 reveal.step(.5f);check(!route.points.equals(path)&&route.points.size()>1&&anim.isActive(),"progressive route draws during drone transition");
 reveal.step(.6f);check(map.circles.get(2).pulses>1,"waypoint pulse happens again as path arrives");
 map.finishCamera();reveal.finish();check(route.points.equals(path)&&caseLine.points.equals(path),"arrival restores exact route including every vertex");
 check(map.cameras.size()==3&&map.pending.pose.bearing==20f,"arrival starts the smooth aerial orbit");
 map.finishCamera();map.finishCamera();check(!anim.isActive()&&done[0]==1,"orbit settles and releases camera ownership");
 check(map.lines.size()==7&&map.options.stream().allMatch(o->o.w==2f&&o.first instanceof ButtCap&&o.last instanceof ButtCap),"feathered glint uses only thin flat-ended highlights");
 ValueAnimator glint=ValueAnimator.created.get(2);glint.step(.5f);
 check(route.points.equals(path)&&map.lines.stream().anyMatch(l->l.visible&&(l.color>>>24)>0),"glint overlays without editing route");
 glint.finish();check(map.lines.stream().allMatch(l->l.removed),"finite glint cleans all overlays");
 GoogleMap second=new GoogleMap();Polyline next=new Polyline(),nextCase=new Polyline();CheckoutRouteAnimation cut=new CheckoutRouteAnimation(second,next,nextCase,path,pins,List.of(2),1f,new CameraUpdate(second.pose),()->{});cut.start();
 second.finishCamera();ValueAnimator.created.get(3).step(.3f);cut.cancel();second.finishCamera();
 check(next.points.equals(path)&&second.cameras.size()==2&&second.circles.stream().allMatch(c->c.removed),"gesture cancellation restores exact route and prevents stale camera orbit");
 GoogleMap eco=new GoogleMap();Polyline er=new Polyline(),ec=new Polyline();
 CheckoutRouteAnimation ecoAnim=new CheckoutRouteAnimation(eco,er,ec,path,pins,List.of(2),1f,new CameraUpdate(eco.pose),()->{},0);
 ecoAnim.start();ValueAnimator ecoReveal=ValueAnimator.created.get(ValueAnimator.created.size()-1);
 check(eco.circles.size()==3,"eco uses one pulse per marker");
 eco.finishCamera();check(eco.pending.pose.tilt==24f,"eco reduces drone tilt");
 eco.finishCamera();ecoReveal.finish();eco.finishCamera();eco.finishCamera();check(eco.lines.size()==3&&er.points.equals(path),"eco glint uses three layers and preserves exact road");
 ecoAnim.cancel();check(eco.lines.stream().allMatch(l->l.removed)&&eco.circles.stream().allMatch(c->c.removed),"eco cleanup");
 System.out.println("CHECKOUT DRONE: "+checks+" checks PASS");
}}'''
}
with tempfile.TemporaryDirectory(prefix='transiva-drone-') as tmp:
 d=Path(tmp)
 for name,src in files.items():
  p=d/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(src)
 subprocess.run([os.environ.get('JAVAC_BIN','javac'),'-d',str(d/'classes'),*map(str,list(d.rglob('*.java'))+[app/'CheckoutRouteAnimation.java',app/'RoutePreparationView.java'])],check=True)
 subprocess.run([os.environ.get('JAVA_BIN','java'),'-cp',str(d/'classes'),'com.transiva.app.DroneProbe'],check=True)
