package com.transiva.app;

import android.content.Context;
import org.json.JSONObject;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Reverse-geocoding boundary with server proxy + bounded retry. */
public final class CustomerGeocodingRepository {
    private final Context context;
    public CustomerGeocodingRepository(Context context) { this.context = context.getApplicationContext(); }

    private static final class Entry {
        final String value; final long until;
        Entry(String value,long until){this.value=value;this.until=until;}
    }
    private static CustomerTransportSession cacheOwner;
    private static long cacheEpoch;
    private static final java.util.LinkedHashMap<String,Entry> cache=new java.util.LinkedHashMap<>(32,0.75f,true);
    private static final java.util.HashMap<String,java.util.concurrent.FutureTask<String>> pending=new java.util.HashMap<>();
    public String reverse(double lat,double lng) {
        if(!Double.isFinite(lat)||!Double.isFinite(lng)||Math.abs(lat)>90||Math.abs(lng)>180)return "";
        String key=String.format(java.util.Locale.US,"%.5f,%.5f",lat,lng);
        long now=android.os.SystemClock.elapsedRealtime();
        final CustomerTransportSession owner=CustomerTransportSession.capture(context);
        if(!owner.matches(context))return "";
        final java.util.concurrent.FutureTask<String> task; final boolean leader; final long epoch;
        synchronized(cache){
            if(!owner.matches(context))return "";
            if(cacheOwner==null||!cacheOwner.matches(context)){cache.clear();pending.clear();cacheOwner=owner;cacheEpoch++;}
            epoch=cacheEpoch;
            Entry e=cache.get(key);if(e!=null&&e.until>now)return e.value;
            java.util.concurrent.FutureTask<String> current=pending.get(key);
            leader=current==null;
            if(leader){if(pending.size()>=16)return "";current=new java.util.concurrent.FutureTask<>(()->fetch(lat,lng));pending.put(key,current);}
            task=current;
        }
        if(leader)task.run();
        String value;
        try{value=task.get(7,java.util.concurrent.TimeUnit.SECONDS);}
        catch(InterruptedException interrupted){if(leader)removePending(key,task);Thread.currentThread().interrupt();return "";}
        catch(Exception ignored){if(leader)removePending(key,task);return "";}
        synchronized(cache){
            if(leader&&pending.get(key)==task)pending.remove(key);
            if(epoch!=cacheEpoch||!owner.matches(context))return "";
            Entry existing=cache.get(key);
            if(existing==null||existing.until<=android.os.SystemClock.elapsedRealtime())cache.put(key,new Entry(value,android.os.SystemClock.elapsedRealtime()+(value.isEmpty()?1500L:300000L)));
            while(cache.size()>64)cache.remove(cache.keySet().iterator().next());
        }
        return value;
    }
    private static void removePending(String key,java.util.concurrent.FutureTask<String> task){
        synchronized(cache){if(pending.get(key)==task)pending.remove(key);}
    }
    private String fetch(double lat, double lng) {
        try {
            String endpoint = CustomerResourceConfig.geocodeEndpoint(context)
                    + "?lat=" + URLEncoder.encode(String.valueOf(lat), StandardCharsets.UTF_8.name())
                    + "&lng=" + URLEncoder.encode(String.valueOf(lng), StandardCharsets.UTF_8.name());
            JSONObject json = TransivaHttpRepository.getJsonWithin(context, endpoint, 6500);
            if (!json.optBoolean("success", false)) return "";
            String address = json.optString("address", "").trim();
            if (!address.isEmpty()) return address;
            return compact(json.optString("display_name", ""));
        } catch (Exception error) {
            TransivaCrashReporter.recordNetworkFailure(error, "GET", "customer_reverse_geocode.php");
            return "";
        }
    }

    private static String compact(String value) {
        if (value == null) return "";
        String[] parts = value.split(","); StringBuilder b = new StringBuilder();
        for (int i=0; i<parts.length && i<3; i++) {
            String p=parts[i].trim(); if(p.isEmpty()) continue; if(b.length()>0)b.append(", "); b.append(p);
        }
        return b.toString();
    }
}
