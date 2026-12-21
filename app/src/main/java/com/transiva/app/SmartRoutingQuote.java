package com.transiva.app;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** Only server-priced route geometry is eligible for a checkout road line. */
final class SmartRoutingQuote {
    final JSONArray points;
    final List<Integer> legEnds;
    final String hash;
    final boolean detour;
    private SmartRoutingQuote(JSONArray points,List<Integer> ends,String hash,boolean detour) {
        this.points=points;this.legEnds=ends;this.hash=hash;this.detour=detour;
    }
    static SmartRoutingQuote parse(JSONObject json,String expectedProfile,int stops) {
        if(json==null||!expectedProfile.equals(json.optString("route_profile")))return null;
        String hash=json.optString("route_hash","");
        JSONArray coords=json.optJSONArray("route_geometry"),ends=json.optJSONArray("route_leg_ends");
        if(!hash.matches("[a-f0-9]{64}")||coords==null||coords.length()<2||coords.length()>50000
                ||ends==null||ends.length()!=stops)return null;
        try {
            JSONArray points=new JSONArray();
            for(int i=0;i<coords.length();i++){
                JSONArray xy=coords.getJSONArray(i);
                double lng=xy.getDouble(0),lat=xy.getDouble(1);
                if(!Double.isFinite(lat)||!Double.isFinite(lng)||Math.abs(lat)>90||Math.abs(lng)>180)return null;
                points.put(new JSONArray().put(lat).put(lng));
            }
            List<Integer> indices=new ArrayList<>();
            int previous=0;
            boolean distinct=true;
            for(int i=0;i<ends.length();i++){
                int end=ends.getInt(i);
                if(end<previous||end>=points.length())return null;
                if(end==previous||end==points.length()-1)distinct=false;
                indices.add(end);previous=end;
            }
            return new SmartRoutingQuote(points,distinct?indices:null,hash,json.optBoolean("route_detour_detected"));
        } catch (Exception invalid) {return null;}
    }

    void draw(TransivaGoogleMapView map,JSONArray stops){
        if(map==null)return;
        map.setWaypoints(stops);
        map.drawCheckoutRoute(points,legEnds,hash);
    }
}
