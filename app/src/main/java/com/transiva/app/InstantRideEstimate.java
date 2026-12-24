package com.transiva.app;

import org.json.JSONArray;
import org.json.JSONObject;

/** Local display-only quote preview using the server's short-lived tariff.
 * Never supplies an order price, route hash, ETA, or quote token. */
final class InstantRideEstimate {
    private InstantRideEstimate() {}
    static long estimate(JSONObject rule,double km,int stops) {
        if(rule==null||!Double.isFinite(km)||km<0||km>160||stops<0||stops>rule.optInt("max_stops",-1))return -1;
        double minimum=rule.optDouble("min_price",-1),fare;
        if("linear".equals(rule.optString("pricing_model"))){
            double base=rule.optDouble("base_fare",-1),rate=rule.optDouble("price_per_km",-1);
            double step=rule.optDouble("rounding_step",-1);
            if(base<0||rate<0||step<=0)return -1;
            fare=Math.ceil(Math.max(minimum,base+km*rate)/step-1e-9)*step;
        }else if("tiered".equals(rule.optString("pricing_model"))){
            double base=rule.optDouble("base_km",-1),mid=Math.max(base,rule.optDouble("mid_to_km",-1));
            double midRate=rule.optDouble("mid_price_per_km",-1),next=rule.optDouble("next_price_per_km",-1);
            if(base<0||midRate<0||next<0)return -1;
            fare=km<=base?minimum:km<=mid?minimum+Math.ceil(km-base)*midRate:
                    minimum+Math.ceil(mid-base)*midRate+Math.ceil(km-mid)*next;
        }else return -1;
        double stop=rule.optDouble("stop_fee",-1),rain=rule.optDouble("rain_surcharge",-1);
        if(minimum<0||stop<0||rain<0)return -1;
        double total=fare+stop*stops+rain;
        return Double.isFinite(total)&&total>0&&total<=Integer.MAX_VALUE?(long)total:-1;
    }
    static long estimateSend(JSONObject rule,double km,int stops,String size,boolean fragile){
        if(rule==null||stops<0||stops>rule.optInt("max_stops",-1))return -1;
        try {
            JSONObject base=new JSONObject(rule.toString());
            base.put("stop_fee",0).put("rain_surcharge",0);
            long raw=estimate(base,km,0);
            if(raw<0)return -1;
            int sizeFee="medium".equals(size)?3000:0;
            long step="linear".equals(rule.optString("pricing_model"))?Math.max(1,rule.optLong("rounding_step",500)):500;
            long total=((raw+sizeFee+(fragile?3000:0)+step-1)/step)*step
                    +stops*rule.optLong("stop_fee",-1)+rule.optLong("rain_surcharge",-1);
            return total>0&&total<=Integer.MAX_VALUE?total:-1;
        }catch(Exception e){return -1;}
    }
    static double directKm(double a,double b,double x,double y,JSONArray stops){
        if(!CustomerGeoMath.valid(a,b)||!CustomerGeoMath.valid(x,y))return Double.NaN;
        double sum=0;
        if(stops!=null)for(int i=0;i<stops.length();i++){
            JSONObject w=stops.optJSONObject(i);if(w==null)return Double.NaN;
            double lat=w.optDouble("latitude",Double.NaN),lng=w.optDouble("longitude",Double.NaN);
            if(!CustomerGeoMath.valid(lat,lng))return Double.NaN;
            sum+=CustomerGeoMath.distanceKm(a,b,lat,lng);a=lat;b=lng;
        }
        return sum+CustomerGeoMath.distanceKm(a,b,x,y);
    }
}
