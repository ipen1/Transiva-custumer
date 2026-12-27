package com.transiva.app;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.FrameMetrics;
import android.view.Window;
import androidx.annotation.RequiresApi;
import java.util.IdentityHashMap;

/** Bounded frame-duration samples; no route, screen content, identity or location. */
final class VisualFrameMetricsV91 {
    private static boolean warmed;
    private VisualFrameMetricsV91(){}
    static void warmOnce(){
        if(warmed)return;
        warmed=true;
        Looper.myQueue().addIdleHandler(()->{
            // Image workers are lazy; do not allocate a worker merely to warm startup.
            return false;
        });
    }
    static void resume(Activity a){
        if(Build.VERSION.SDK_INT>=24 && !BuildConfig.LOCAL_VERIFICATION) Api24.resume(a);
    }
    static void pause(Activity a){
        if(Build.VERSION.SDK_INT>=24)Api24.pause(a);
    }
    @RequiresApi(24)
    private static final class Api24 {
        private static final IdentityHashMap<Activity,Sample> active=new IdentityHashMap<>();
        private static int sessions;
        static void resume(Activity a){
            if(sessions>=6||active.containsKey(a)||a.getWindow()==null)return;
            Sample s=new Sample(a);
            try{
                a.getWindow().addOnFrameMetricsAvailableListener(s,new Handler(Looper.getMainLooper()));
                active.put(a,s);++sessions;
            }catch(RuntimeException ignored){}
        }
        static void pause(Activity a){
            Sample s=active.remove(a);
            if(s==null)return;
            try{a.getWindow().removeOnFrameMetricsAvailableListener(s);}catch(RuntimeException ignored){}
            if(s.frames==0)return;
            Bundle b=new Bundle();
            b.putLong("frames",s.frames);b.putLong("over_32ms",s.slow);b.putLong("over_frame_budget",s.overBudget);
            b.putLong("max_frame_ms",s.maxNs/1000000L);b.putLong("dropped_callbacks",s.dropped);
            CustomerAnalytics.event(a.getApplicationContext(),"customer_frame_sample",b);
        }
        private static final class Sample implements Window.OnFrameMetricsAvailableListener {
            final Activity owner; long frames,slow,maxNs,dropped,overBudget;
            final long budgetNs;
            Sample(Activity a){owner=a;float rate=60f;
                try{rate=a.getWindowManager().getDefaultDisplay().getRefreshRate();}catch(RuntimeException ignored){}
                budgetNs=(long)(1_000_000_000d/Math.max(30f,Math.min(240f,rate)));
            }
            @Override public void onFrameMetricsAvailable(Window w,FrameMetrics m,int n){
                if(active.get(owner)!=this)return;
                long duration=m.getMetric(FrameMetrics.TOTAL_DURATION);
                dropped+=Math.max(0,n);
                if(duration<=0)return;
                ++frames;if(duration>32000000L)++slow;if(duration>budgetNs)++overBudget;
                maxNs=Math.max(maxNs,duration);
                if(frames>=120)pause(owner);
            }
        }
    }
}
