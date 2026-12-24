package com.transiva.app;
import java.util.LinkedHashMap;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;
/** Verified road-leg distances can inform a local preview only. Never construct a final route or quote. */
final class RideFarePreviewCache {
    private static final long TTL=120000L;
    private static final class Value { final double km; final long until; Value(double km,long until){this.km=km;this.until=until;} }
    private final LinkedHashMap<String,Value> cache=new LinkedHashMap<>(64,.75f,true);
    private static String key(String profile,double a,double b,double c,double d){
        return String.format(Locale.US,"%s|%.7f,%.7f>%.7f,%.7f",profile,a,b,c,d);
    }
    private static double[][] points(double a,double b,double x,double y,JSONArray stops){
        int n=stops==null?0:stops.length();double[][] p=new double[n+2][2];p[0]=new double[]{a,b};p[n+1]=new double[]{x,y};
        for(int i=0;i<n;i++){JSONObject w=stops.optJSONObject(i);if(w==null)return null;p[i+1]=new double[]{w.optDouble("latitude",Double.NaN),w.optDouble("longitude",Double.NaN)};}
        for(double[] v:p)if(!CustomerGeoMath.valid(v[0],v[1]))return null;return p;
    }
    void remember(String profile,double a,double b,double x,double y,JSONArray stops,JSONArray legs,long now){
        double[][] p=points(a,b,x,y,stops);if(p==null||legs==null||legs.length()!=p.length-1)return;
        for(int i=0;i<legs.length();i++){double km=legs.optDouble(i,Double.NaN);if(!Double.isFinite(km)||km<0||km>160)return;}
        for(int i=0;i<legs.length();i++){cache.put(key(profile,p[i][0],p[i][1],p[i+1][0],p[i+1][1]),new Value(legs.optDouble(i),now+TTL));}
        while(cache.size()>64)cache.remove(cache.keySet().iterator().next());
    }
    double distance(String profile,double a,double b,double x,double y,JSONArray stops,long now){
        double[][] p=points(a,b,x,y,stops);if(p==null)return Double.NaN;double total=0;
        for(int i=0;i<p.length-1;i++){Value v=cache.get(key(profile,p[i][0],p[i][1],p[i+1][0],p[i+1][1]));if(v==null||now>=v.until)return Double.NaN;total+=v.km;}return total;
    }
}
