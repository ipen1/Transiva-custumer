package com.transiva.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.location.Location;
import android.os.SystemClock;
import android.view.animation.LinearInterpolator;

import com.google.android.gms.maps.CameraUpdate;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.model.ButtCap;
import com.google.android.gms.maps.model.CameraPosition;
import com.google.android.gms.maps.model.Circle;
import com.google.android.gms.maps.model.CircleOptions;
import com.google.android.gms.maps.model.JointType;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.Polyline;
import com.google.android.gms.maps.model.PolylineOptions;

import java.util.ArrayList;
import java.util.List;

/** Cinematic checkout presentation only; final route is always the server geometry. */
final class CheckoutRouteAnimation {
    private static final int START_CUE_MS = 180;
    private static final int ARRIVAL_CUE_MS = 360;
    private static final int MAX_VERTICES = 1800;
    private static final int FEATHERS = 7;
    private final GoogleMap map;
    private final Polyline route, casing;
    private final List<LatLng> points;
    private final LatLng[] anchors;
    private final Circle[] inner, outer;
    private final Polyline[] light;
    private final int tier, revealFrameMs, shimmerFrameMs;
    private final ArrayList<LatLng> revealBuffer=new ArrayList<>();
    private final ArrayList<LatLng> lightBuffer=new ArrayList<>();
    private float frameZoom;
    private final float[] distance, arrival;
    private final float density;
    private final CameraUpdate overview;
    private final Runnable settled;
    private ValueAnimator timeline, shimmer;
    private CameraPosition fitted;
    private boolean active = true, finalRouteShown, revealDone, droneReady, closed;
    private int cameraGeneration,renderedFrames;
    private long visualStarted,maxRenderGap;
    private boolean cinematicCompleted;
    int renderedFrames(){return renderedFrames;}
    long maxRenderGap(){return maxRenderGap;}
    long visualDuration(){return Math.max(0,SystemClock.elapsedRealtime()-visualStarted);}
    boolean cinematicCompleted(){return cinematicCompleted;}

    CheckoutRouteAnimation(GoogleMap map, Polyline route, Polyline casing, List<LatLng> fullRoute,
                           List<Marker> markers, List<Integer> legEnds, float density, CameraUpdate overview,
                           Runnable settled) {
        this(map,route,casing,fullRoute,markers,legEnds,density,overview,settled,1);
    }
    CheckoutRouteAnimation(GoogleMap map, Polyline route, Polyline casing, List<LatLng> fullRoute,
                           List<Marker> markers, List<Integer> legEnds, float density, CameraUpdate overview,
                           Runnable settled,int tier) {
        this.tier=Math.max(0,Math.min(2,tier));
        revealFrameMs=this.tier==0?33:this.tier==2?16:24;
        shimmerFrameMs=this.tier==0?48:this.tier==2?24:32;
        light=new Polyline[this.tier==0?3:FEATHERS];
        this.map=map;this.route=route;this.casing=casing;this.density=density;
        this.overview=overview;this.settled=settled;
        // Do not simplify or substitute local turns. The caller limits animated vertex count.
        points=new ArrayList<>(fullRoute);
        anchors=new LatLng[markers.size()];inner=new Circle[anchors.length];outer=new Circle[anchors.length];
        arrival=new float[anchors.length];distance=new float[points.size()];
        for(int i=0;i<anchors.length;i++)anchors[i]=markers.get(i).getPosition();
        float[] step=new float[1];
        for(int i=1;i<points.size();i++){
            LatLng a=points.get(i-1),b=points.get(i);
            Location.distanceBetween(a.latitude,a.longitude,b.latitude,b.longitude,step);
            distance[i]=distance[i-1]+(Float.isFinite(step[0])?Math.max(0,step[0]):0);
        }
        for(int i=0;i<legEnds.size();i++)arrival[i+1]=distance[legEnds.get(i)];
        arrival[arrival.length-1]=total();
    }

    void start(){
        visualStarted=SystemClock.elapsedRealtime();
        if(points.size()<2||points.size()>MAX_VERTICES||total()<1f){finishWithoutEffects();return;}
        try{
            // Actual marker positions remain fixed; use geographically anchored pulse rings.
            for(int i=0;i<anchors.length;i++){
                inner[i]=pulseCircle(anchors[i],1.5f,7.1f);
                if(tier>0)outer[i]=pulseCircle(anchors[i],.9f,7f);
            }
            setLine(points.subList(0,1));
            // The network request is already finished. Camera framing and reveal run in parallel.
            camera(overview,220,()->{
                fitted=map.getCameraPosition();
                camera(drone(-12f,tier==0?24f:34f),820,()->{droneReady=true;maybeOrbit();});
            });
            reveal();
        }catch(RuntimeException optionalVisualFailure){cancel();notifySettled();}
    }

    private Circle pulseCircle(LatLng anchor,float width,float z){
        return map.addCircle(new CircleOptions().center(anchor).radius(.1)
                .fillColor(0x00000000).strokeColor(0x00000000)
                .strokeWidth(width*density).zIndex(z).visible(false));
    }
    private void camera(CameraUpdate update,int duration,Runnable next){
        final int token=++cameraGeneration;
        map.animateCamera(update,duration,new GoogleMap.CancelableCallback(){
            @Override public void onFinish(){
                if(!closed&&active&&token==cameraGeneration){
                    try{next.run();}catch(RuntimeException ignored){cancel();notifySettled();}
                }
            }
            @Override public void onCancel(){
                if(!closed&&active&&token==cameraGeneration){cancel();notifySettled();}
            }
        });
    }
    private CameraUpdate drone(float relativeBearing,float tilt){
        CameraPosition base=fitted==null?map.getCameraPosition():fitted;
        // Pull back slightly when tilting/rotating, preserving room for all markers and route.
        float zoom=Math.max(map.getMinZoomLevel(),base.zoom-.63f);
        float bearing=(base.bearing+relativeBearing+360f)%360f;
        CameraPosition pose=new CameraPosition.Builder(base).target(base.target)
                .zoom(zoom).tilt(tilt).bearing(bearing).build();
        return CameraUpdateFactory.newCameraPosition(pose);
    }
    private void reveal(){
        float total=total();
        int lengthCue=(int)Math.min(420,Math.max(0,Math.log1p(total/450f)*125));
        int travelMs=Math.min(1450,620+lengthCue+100*Math.max(0,anchors.length-2));
        int finish=START_CUE_MS+travelMs;
        int duration=finish+ARRIVAL_CUE_MS;
        timeline=ValueAnimator.ofFloat(0,duration);
        timeline.setDuration(duration);timeline.setInterpolator(new LinearInterpolator());
        final long[] last={-1000L};final int[] cadence={revealFrameMs},slow={0};
        timeline.addUpdateListener(frame->{
            if(closed)return;
            long now=SystemClock.elapsedRealtime();
            long gap=now-last[0];
            if(gap<cadence[0])return;
            if(last[0]>=0&&gap>cadence[0]*2L){if(++slow[0]>=3)cadence[0]=Math.min(48,cadence[0]+8);}
            else slow[0]=Math.max(0,slow[0]-1);
            if(last[0]>=0)maxRenderGap=Math.max(maxRenderGap,gap);
            renderedFrames++;last[0]=now;
            try{
                frameZoom=map.getCameraPosition().zoom;
                float elapsed=(float)frame.getAnimatedValue();
                if(elapsed>=START_CUE_MS&&elapsed<finish){
                    float tip=total*Math.min(1,(elapsed-START_CUE_MS)/travelMs);
                    setLine(slice(0,tip,revealBuffer));
                }else if(elapsed>=finish){showFinalRoute();}
                for(int i=0;i<anchors.length;i++){
                    // All markers breathe first; each visited marker then receives its own pulse.
                    float initial=elapsed-i*22f;
                    float hit=elapsed-(START_CUE_MS+travelMs*arrival[i]/total);
                    if(hit>=0&&hit<ARRIVAL_CUE_MS)pulse(i,hit/ARRIVAL_CUE_MS,1f);
                    else if(initial>=0&&initial<START_CUE_MS)pulse(i,initial/START_CUE_MS,.58f);
                    else hidePulse(i);
                }
            }catch(RuntimeException ignored){cancel();notifySettled();}
        });
        timeline.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator a){
                if(closed)return;
                try{showFinalRoute();removePulses();revealDone=true;maybeOrbit();}
                catch(RuntimeException ignored){cancel();notifySettled();}
            }
        });
        timeline.start();
    }
    private void pulse(int i,float f,float strength){
        float easing=1-(1-f)*(1-f);
        float fade=(float)Math.sin(Math.PI*Math.min(1,Math.max(0,f)));
        int color=i==0?0xFF55E4BF:(i==anchors.length-1?0xFFFFA9CA:0xFFFFCE76);
        if(outer[i]!=null){
            outer[i].setRadius(mapRadius(anchors[i],13+24*easing));
            outer[i].setStrokeColor(alpha(color,Math.round(115*strength*fade)));outer[i].setVisible(true);
        }
        inner[i].setRadius(mapRadius(anchors[i],8+13*easing));
        inner[i].setStrokeColor(alpha(color,Math.round(210*strength*fade)));
        inner[i].setVisible(true);
    }
    private void hidePulse(int i){
        if(inner[i]!=null&&inner[i].isVisible())inner[i].setVisible(false);
        if(outer[i]!=null&&outer[i].isVisible())outer[i].setVisible(false);
    }
    private void maybeOrbit(){
        if(closed||!active||!revealDone||!droneReady)return;
        droneReady=false;
        // Subtle aerial pan after the destination cue; no excessive 360-degree spin.
        camera(drone(tier==0?12f:20f,tier==0?27f:38f),900,()->camera(drone(0f,tier==0?20f:26f),560,()->{
            active=false;cinematicCompleted=true;
            startShimmer();notifySettled();
        }));
    }

    /** Seven thin, flat-ended translucent segments taper to zero alpha on both sides.
     * No wide tube, solid highlight capsule, moving bead, or synthetic road. */
    private void startShimmer(){
        if(closed||total()<1f)return;
        stopShimmer();
        try{
            for(int i=0;i<light.length;i++){
                light[i]=map.addPolyline(new PolylineOptions().width((tier==0?1.5f:2f)*density)
                        .color(0x00FFFFFF).zIndex(3.05f)
                        .jointType(JointType.ROUND).startCap(new ButtCap()).endCap(new ButtCap()));
            }
            shimmer=ValueAnimator.ofFloat(0,1);
            shimmer.setDuration(3600);shimmer.setRepeatCount(2);
            shimmer.setInterpolator(new LinearInterpolator());
            final long[] last={-1000L};final int[] cadence={shimmerFrameMs},slow={0};
            shimmer.addUpdateListener(a->{
                if(closed)return;
                long now=SystemClock.elapsedRealtime(),gap=now-last[0];
                if(gap<cadence[0])return;
                if(last[0]>=0&&gap>cadence[0]*2L){if(++slow[0]>=3)cadence[0]=Math.min(64,cadence[0]+8);}
                else slow[0]=Math.max(0,slow[0]-1);
                last[0]=now;
                try{
                    float total=total();
                    // The highlight is a short screen-scale glint, not a long filled bar.
                    frameZoom=map.getCameraPosition().zoom;
                    float screenMeters=(float)mapRadius(points.get(0),42);
                    float span=Math.max(.1f,Math.min(total*.075f,screenMeters));
                    float lead=-span+(total+2*span)*(float)a.getAnimatedValue();
                    for(int i=0;i<light.length;i++){
                        float from=lead-span+span*i/light.length,to=lead-span+span*(i+1)/light.length;
                        Polyline line=light[i];if(line==null)continue;
                        if(to<=0||from>=total){line.setVisible(false);continue;}
                        float lo=Math.max(0,from),hi=Math.min(total,to);
                        if(hi<=lo){line.setVisible(false);continue;}
                        float weight=(float)Math.sin(Math.PI*(i+.5)/light.length);
                        int opacity=Math.round(155*weight*weight);
                        line.setColor(alpha(0xFFE8FAFF,opacity));
                        line.setPoints(slice(lo,hi,lightBuffer));line.setVisible(true);
                    }
                }catch(RuntimeException ignored){stopShimmer();}
            });
            shimmer.addListener(new AnimatorListenerAdapter(){
                @Override public void onAnimationEnd(Animator a){removeLight();shimmer=null;}
            });
            shimmer.start();
        }catch(RuntimeException ignored){stopShimmer();}
    }
    private static int alpha(int color,int opacity){return (color&0x00FFFFFF)|(Math.max(0,Math.min(255,opacity))<<24);}
    private double mapRadius(LatLng at,float dp){
        return Math.max(.1,dp*density*156543.03392*Math.max(.01,Math.cos(Math.toRadians(at.latitude)))/Math.pow(2,frameZoom));
    }
    private float total(){return distance.length==0?0:distance[distance.length-1];}
    private void setLine(List<LatLng> line){casing.setPoints(line);route.setPoints(line);}
    private void showFinalRoute(){if(!finalRouteShown){setLine(points);finalRouteShown=true;}}
    private List<LatLng> slice(float from,float to,ArrayList<LatLng> line){
        int a=segment(from),b=segment(to);
        line.clear();line.ensureCapacity(b-a+2);
        line.add(interpolate(a,from));
        for(int i=a+1;i<=b;i++)line.add(points.get(i));
        line.add(interpolate(b,to));
        return line;
    }
    private int segment(float m){
        int low=0,high=distance.length-1;
        while(high-low>1){int mid=(low+high)/2;if(distance[mid]<=m)low=mid;else high=mid;}
        return low;
    }
    private LatLng interpolate(int i,float m){
        LatLng a=points.get(i),b=points.get(i+1);float length=distance[i+1]-distance[i];
        if(length<=0)return b;
        float f=Math.max(0,Math.min(1,(m-distance[i])/length));
        double delta=(b.longitude-a.longitude+540)%360-180;
        return new LatLng(a.latitude+(b.latitude-a.latitude)*f,a.longitude+delta*f);
    }
    boolean isActive(){return active&&!closed;}
    boolean anchorsPickup(LatLng p){return anchors.length>0&&anchors[0].equals(p);}
    boolean anchorsDelivery(LatLng p){return anchors.length>0&&anchors[anchors.length-1].equals(p);}
    private void notifySettled(){if(settled!=null)settled.run();}
    private void finishWithoutEffects(){active=false;showFinalRoute();notifySettled();}
    void cancel(){
        if(closed)return;
        closed=true;active=false;cameraGeneration++;
        if(timeline!=null){ValueAnimator a=timeline;timeline=null;a.cancel();}
        try{showFinalRoute();}catch(RuntimeException ignored){}
        removePulses();stopShimmer();
    }
    private void removePulses(){
        for(int i=0;i<anchors.length;i++){
            if(inner[i]!=null){try{inner[i].remove();}catch(RuntimeException ignored){}inner[i]=null;}
            if(outer[i]!=null){try{outer[i].remove();}catch(RuntimeException ignored){}outer[i]=null;}
        }
    }
    private void stopShimmer(){
        if(shimmer!=null){ValueAnimator a=shimmer;shimmer=null;a.cancel();}
        removeLight();
    }
    private void removeLight(){
        for(int i=0;i<light.length;i++)if(light[i]!=null){
            try{light[i].remove();}catch(RuntimeException ignored){}light[i]=null;
        }
    }
}
