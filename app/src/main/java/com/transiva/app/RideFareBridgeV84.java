package com.transiva.app;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.LinkedHashMap;

/** No token or geometry is retained here. A preview never authorizes a ride.
 * Keys include exact ordered pins, profile, payment, voucher and points mode;
 * selection is a separate hash. All entries are private to the activity session.
 */
final class RideFareBridgeV84 {
    static final int MODEL=0, ROAD=1, SERVER=2;
    static final class Preview {
        final long amount; final double km; final int minutes, source;
        Preview(long amount,double km,int minutes,int source){
            this.amount=amount;this.km=km;this.minutes=minutes;this.source=source;
        }
    }
    private static final class Entry {
        final Preview value; final long at, ttl;
        Entry(Preview p,long at,long ttl){value=p;this.at=at;this.ttl=ttl;}
    }
    private final LinkedHashMap<String,Entry> cache=new LinkedHashMap<>(16,.75f,true);
    private RideFarePreviewEngineV83 road=new RideFarePreviewEngineV83();
    private static String slot(String input,String choice){return input+"|choice="+choice;}
    private static boolean hash(String h){return h!=null&&h.matches("[a-f0-9]{64}");}
    private void put(String input,String choice,long amount,double km,int minutes,long now,long ttl){
        if(input==null||input.isEmpty()||amount<0||amount>Integer.MAX_VALUE||!Double.isFinite(km)||km<0||km>160||minutes<1||ttl<=0)return;
        cache.put(slot(input,choice),new Entry(new Preview(amount,km,minutes,SERVER),now,Math.min(ttl,20000L)));
        while(cache.size()>24)cache.remove(cache.keySet().iterator().next());
    }
    void clear(){cache.clear();road=new RideFarePreviewEngineV83();}
    void remember(String routeKey,String fareInput,String selected,JSONObject quote,boolean automatic,long now){
        if(quote==null||!quote.optBoolean("success"))return;
        String h=quote.optString("route_hash");
        if(!hash(h))return;
        double km=quote.optDouble("distance_km",Double.NaN);int min=quote.optInt("duration_minutes");
        boolean prepared=quote.optBoolean("fare_prepared")&&quote.optInt("fare_bridge_version")==84
                &&quote.optBoolean("route_only")&&!quote.has("quote_token")&&!quote.optBoolean("price_guaranteed");
        if(prepared){
            if(!automatic||!selected.isEmpty())return;
            long ttl=Math.min(15,Math.max(0,quote.optInt("valid_for_seconds",0)))*1000L;
            put(fareInput,"",quote.optLong("fare_preview",-1),km,min,now,ttl);
            if(ttl>0)road.remember(routeKey,h,km,min,true,now);
            return;
        }
        if(quote.optBoolean("route_only")&&!quote.has("quote_token")){
            if(automatic&&selected.isEmpty())road.remember(routeKey,h,km,min,true,now);
            return;
        }
        if(!hash(quote.optString("quote_token"))||!quote.optBoolean("price_guaranteed")
                ||!selected.isEmpty()&&!h.equals(selected))return;
        long ttl=Math.min(20,Math.max(0,quote.optInt("quote_valid_for_seconds",0)-5))*1000L;
        long amount=quote.optLong("price",-1);
        put(fareInput,h,amount,km,min,now,ttl);
        if(automatic)put(fareInput,"",amount,km,min,now,ttl);
        road.remember(routeKey,h,km,min,automatic,now);
        JSONArray options=quote.optJSONArray("route_options");
        for(int i=0;options!=null&&i<Math.min(3,options.length());i++){
            JSONObject option=options.optJSONObject(i);
            if(option==null)continue;
            String alt=option.optString("route_hash");
            if(!hash(alt)||h.equals(alt))continue;
            put(fareInput,alt,option.optLong("fare_preview",-1),option.optDouble("distance_km",Double.NaN),
                    option.optInt("duration_minutes"),now,ttl);
        }
    }
    void rememberOptionDistance(String routeKey,String selected,JSONObject option,long now){
        if(option==null||!hash(selected)||!selected.equals(option.optString("route_hash")))return;
        road.remember(routeKey,selected,option.optDouble("distance_km",Double.NaN),
                option.optInt("duration_minutes"),false,now);
    }
    Preview preview(String routeKey,String fareInput,String selected,JSONObject policy,double directKm,int stops,long now,boolean catalog){
        if(catalog)return null; // explicit search is not a cached selection
        Entry entry=cache.get(slot(fareInput,selected));
        if(entry!=null&&now>=entry.at&&now-entry.at<entry.ttl)return entry.value;
        // V8.3 exact road fallback still wins over model distance, uses current tariff policy.
        if(!Double.isFinite(directKm)||directKm<0||directKm>160)return null;
        double factor=policy==null?1.25:policy.optDouble("preview_road_factor",1.25);
        if(!Double.isFinite(factor)||factor<1||factor>1.5)factor=1.25;
        double modelKm=Math.min(160,Math.max(directKm,directKm*factor));
        RideFarePreviewEngineV83.Preview p=road.preview(routeKey,selected,fareInput,null,"",policy,modelKm,stops,now);
        if(p==null)return null;
        return new Preview(p.amount,p.km,p.minutes,p.source==RideFarePreviewEngineV83.Preview.DIRECT?MODEL:ROAD);
    }
}
