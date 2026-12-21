package com.transiva.app;
import org.json.*;

final class SharedDriverRouteV42 {
    static final class Remaining {
        final JSONArray points;final double meters,seconds;
        Remaining(JSONArray p,double m,double s){points=p;meters=m;seconds=s;}
    }
    private static boolean valid(double a,double b){return Double.isFinite(a)&&Double.isFinite(b)&&Math.abs(a)<=90&&Math.abs(b)<=180;}
    private static double dist(double a,double b,double c,double d){
        double dy=Math.toRadians(c-a),dx=Math.toRadians(d-b),v=Math.sin(dy/2)*Math.sin(dy/2)+Math.cos(Math.toRadians(a))*Math.cos(Math.toRadians(c))*Math.sin(dx/2)*Math.sin(dx/2);
        return 12742000*Math.asin(Math.min(1,Math.sqrt(Math.max(0,v))));
    }
    static Remaining remaining(JSONObject root,double lat,double lng){
        if(root==null||!valid(lat,lng))return null;
        try{
            JSONArray routes=root.optJSONArray("routes");JSONObject route=routes==null?null:routes.optJSONObject(0);if(route==null)return null;
            JSONObject geometry=route.optJSONObject("geometry");JSONArray pts=geometry==null?null:geometry.optJSONArray("coordinates");
            if(pts==null||pts.length()<2||pts.length()>50000)return null;
            double m=route.optDouble("distance"),s=route.optDouble("duration");if(!Double.isFinite(m)||!Double.isFinite(s)||m<0||s<0)return null;
            double scale=Math.cos(Math.toRadians(lat)),total=0,best=Double.POSITIVE_INFINITY,progress=0,projLat=0,projLng=0;int index=-1;
            for(int i=1;i<pts.length();i++){
                JSONArray a=pts.optJSONArray(i-1),b=pts.optJSONArray(i);if(a==null||b==null)return null;
                double ay=a.optDouble(1),ax=a.optDouble(0),by=b.optDouble(1),bx=b.optDouble(0);if(!valid(ay,ax)||!valid(by,bx))return null;
                double dx=(bx-ax)*scale,dy=by-ay,len=dx*dx+dy*dy;
                double t=len==0?0:Math.max(0,Math.min(1,((lng-ax)*scale*dx+(lat-ay)*dy)/len));
                double py=ay+(by-ay)*t,px=ax+(bx-ax)*t,gap=dist(lat,lng,py,px),seg=dist(ay,ax,by,bx);
                if(gap<best){best=gap;index=i;progress=total+seg*t;projLat=py;projLng=px;}total+=seg;
            }
            if(index<1||best>60||total<=0)return null;
            JSONArray out=new JSONArray().put(new JSONArray().put(projLat).put(projLng));
            for(int i=index;i<pts.length();i++){JSONArray xy=pts.getJSONArray(i);out.put(new JSONArray().put(xy.getDouble(1)).put(xy.getDouble(0)));}
            double fraction=Math.max(0,1-progress/total);
            double travelled=m*(1-fraction),stepStart=0,stepTime=0,remainingTime=0;
            JSONArray legs=route.optJSONArray("legs");
            for(int l=0;legs!=null&&l<legs.length();l++){
                JSONObject leg=legs.optJSONObject(l);JSONArray steps=leg==null?null:leg.optJSONArray("steps");
                for(int k=0;steps!=null&&k<steps.length();k++){
                    JSONObject step=steps.optJSONObject(k);if(step==null)continue;
                    double length=step.optDouble("distance",0),time=step.optDouble("duration",0);
                    if(!Double.isFinite(length)||!Double.isFinite(time)||length<0||time<0)continue;
                    stepTime+=time;if(travelled<=stepStart)remainingTime+=time;else if(length>0&&travelled<stepStart+length)remainingTime+=time*(1-(travelled-stepStart)/length);
                    stepStart+=length;
                }
            }
            double eta=stepTime>0&&Math.abs(stepStart-m)<=Math.max(20,m*.1)?remainingTime*s/stepTime:s*fraction;
            return new Remaining(out,m*fraction,Math.max(0,eta));
        }catch(JSONException e){return null;}
    }
}
