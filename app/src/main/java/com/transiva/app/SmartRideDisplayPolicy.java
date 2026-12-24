package com.transiva.app;

/** V8.1 pure presentation helpers: never use shortened addresses as order data. */
final class SmartRideDisplayPolicy {
    private SmartRideDisplayPolicy(){}
    static String address(String raw){
        if(raw==null)return "";
        String clean=raw.replace('\n',' ').trim();
        String[] parts=clean.split(",\\s*");
        if(parts.length<2)return clean;
        String first=parts[0].trim(),second=parts[1].trim();
        if(first.matches("(?i)[23456789CFGHJMPQRVWX]{4,8}\\+[23456789CFGHJMPQRVWX]{2,3}"))return second;
        // Keep the landmark and locality when the middle token is a street.
        if(parts.length>=3&&second.matches("(?i)^(jalan|jl\\.?|jln\\.?)\\s+.*")&&!parts[2].trim().isEmpty())
            return first+", "+parts[2].trim();
        return second.isEmpty()?first:first+", "+second;
    }
    static boolean overlaps(int x,int y,int pinX,int pinY,float density){
        // The pickup/destination artwork extends upwards from its true tip.
        return Math.abs((long)x-pinX)<27*density && y>pinY-49*density && y<pinY+24*density;
    }
}
