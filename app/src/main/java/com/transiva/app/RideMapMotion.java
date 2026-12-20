package com.transiva.app;

/** Pure, display-only math for nearby transport markers and road access lines. */
final class RideMapMotion {
    static final float PICKUP_X=.494f, PICKUP_Y=.927f;
    static final float DELIVERY_X=.488f, DELIVERY_Y=.933f;
    private RideMapMotion() {}

    static String driverKey(String driverId,String id,String username,double lat,double lng){
        if(usable(driverId))return "id:"+driverId.trim();
        if(usable(id))return "id:"+id.trim();
        if(usable(username))return "user:"+username.trim();
        // No stable identity: never animate a different person with the same name.
        return "position:"+Double.toString(lat)+","+Double.toString(lng);
    }
    private static boolean usable(String value){
        return value!=null&&!value.trim().isEmpty()&&!"0".equals(value.trim())&&!"null".equalsIgnoreCase(value.trim());
    }
    static double firstBearing(double... values){
        for(double x:values)if(Double.isFinite(x)&&x>=0&&x<=360)return normalize(x);
        return Double.NaN;
    }
    static double normalize(double x){
        if(!Double.isFinite(x))return 0;
        return ((x%360)+360)%360;
    }
    static double shortestTurn(double from,double to){
        return ((normalize(to)-normalize(from)+540)%360)-180;
    }
    static double longitudeAt(double from,double to,double fraction){
        if(fraction>=1)return to;
        return ((from+shortestTurn(from,to)*fraction+540)%360)-180;
    }
    static long durationMs(double meters,long elapsedMs){
        if(!Double.isFinite(meters)||meters>750||elapsedMs>45000||elapsedMs<0)return 0;
        if(meters<.6)return 0;
        long preferred=(long)(650+meters*22);
        long max=Math.min(3600,Math.max(850,elapsedMs*3/4));
        return Math.max(650,Math.min(preferred,max));
    }
    /** Closest point on the ordered route suffix, not merely a route vertex.
     * Returns segment index + fraction, monotonically nondecreasing for stops. */
    static double routeProjection(double[][] route,double lat,double lng,double minimum){
        double scale=Math.max(1e-6,Math.cos(Math.toRadians(lat)));
        int first=Math.max(0,Math.min(route.length-2,(int)Math.floor(minimum)));
        double result=minimum,best=Double.POSITIVE_INFINITY;
        for(int i=first;i<route.length-1;i++){
            double ax=shortestTurn(lng,route[i][1])*scale,ay=route[i][0]-lat;
            double dx=shortestTurn(route[i][1],route[i+1][1])*scale,dy=route[i+1][0]-route[i][0];
            double len=dx*dx+dy*dy;
            double lower=i==first?Math.max(0,Math.min(1,minimum-i)):0;
            double f=len==0?lower:Math.max(lower,Math.min(1,-(ax*dx+ay*dy)/len));
            double x=ax+dx*f,y=ay+dy*f,d=x*x+y*y;
            if(d<best){best=d;result=i+f;}
        }
        return result;
    }
    static double smoothHeading(double fraction){
        return fraction*fraction*(3-2*fraction);
    }

    static boolean needsAccessLine(double distanceMeters){
        return Double.isFinite(distanceMeters)&&distanceMeters>1.0;
    }
}
