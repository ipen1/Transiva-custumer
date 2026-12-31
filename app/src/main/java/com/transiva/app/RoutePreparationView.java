package com.transiva.app;

import android.animation.ValueAnimator;
import android.os.SystemClock;
import android.view.animation.LinearInterpolator;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.model.Circle;
import com.google.android.gms.maps.model.CircleOptions;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.Marker;
import java.util.ArrayList;
import java.util.List;

/** Waiting effect on actual map pins while the existing server request is in flight.
 * Not an overlay card: no capsule, no artificial path, no delay to checkout. */
final class RoutePreparationView {
    private final GoogleMap map;
    private final float density;
    private final List<Marker> markers;
    private final List<Circle> rings=new ArrayList<>();
    private ValueAnimator animator;
    private final int frameMs;
    RoutePreparationView(GoogleMap map,List<Marker> markers,float density){
        this(map,markers,density,1);
    }
    RoutePreparationView(GoogleMap map,List<Marker> markers,float density,int tier){
        this.map=map;this.markers=new ArrayList<>(markers);this.density=density;
        frameMs=tier==0?50:tier==2?24:33;
    }
    void start(){
        stop();
        try{
            for(Marker marker:markers){
                rings.add(map.addCircle(new CircleOptions().center(marker.getPosition()).radius(.1)
                    .strokeWidth(1.4f*density).strokeColor(0x006EE7FF).fillColor(0x00000000).zIndex(7f)));
            }
            if(rings.isEmpty())return;
            animator=ValueAnimator.ofFloat(0,1);
            animator.setDuration(1300);animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.setInterpolator(new LinearInterpolator());
            final long[] last={-1000L};
            animator.addUpdateListener(a->{
                long now=SystemClock.elapsedRealtime();if(now-last[0]<frameMs)return;last[0]=now;
                try{
                    float f=(float)a.getAnimatedValue();
                    double zoomScale=156543.03392/Math.pow(2,map.getCameraPosition().zoom);
                    for(int i=0;i<rings.size();i++){
                        LatLng at=markers.get(i).getPosition();
                        float t=(f+i*.12f)%1f;
                        float fade=(float)Math.sin(Math.PI*t);
                        int alpha=Math.round(145*fade);
                        Circle ring=rings.get(i);
                        ring.setCenter(at);
                        double metersPerPx=zoomScale*Math.max(.01,Math.cos(Math.toRadians(at.latitude)));
                        ring.setRadius(Math.max(.1,(10+25*t)*density*metersPerPx));
                        ring.setStrokeColor((alpha<<24)|0x006EE7FF);
                    }
                }catch(RuntimeException ignored){stop();}
            });
            animator.start();
        }catch(RuntimeException visualError){stop();}
    }
    void stop(){
        if(animator!=null){ValueAnimator a=animator;animator=null;a.cancel();}
        for(Circle ring:rings)try{ring.remove();}catch(RuntimeException ignored){}
        rings.clear();
    }
}
