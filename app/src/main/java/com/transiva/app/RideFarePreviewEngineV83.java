package com.transiva.app;

import org.json.JSONObject;

/**
 * Stable display-only fare module. Never returns consent tokens, route geometry
 * or an approved order fare. Caller must verify on the server before booking.
 */
final class RideFarePreviewEngineV83 {
    static final class Preview {
        static final int DIRECT=0, ROAD=1, OPTION=2;
        final long amount;
        final double km;
        final int minutes, source;
        Preview(long amount,double km,int minutes,int source){
            this.amount=amount;this.km=km;this.minutes=minutes;this.source=source;
        }
    }
    private String roadKey="",roadHash="";
    private double roadKm=Double.NaN;
    private int roadMinutes;
    private long roadUntil;
    private boolean automaticEligible;

    void remember(String key,String hash,double km,int minutes,boolean suitableForAutomatic,long now){
        if(key==null||hash==null||!hash.matches("[a-f0-9]{64}")||!Double.isFinite(km)||km<0||km>160||minutes<=0)return;
        roadKey=key;roadHash=hash;roadKm=km;roadMinutes=minutes;
        roadUntil=now+60000L;automaticEligible=suitableForAutomatic;
    }
    Preview preview(String key,String choice,String inputKey,JSONObject option,String optionInput,
                    JSONObject policy,double directKm,int stops,long now){
        String selected=choice==null?"":choice;
        if(!selected.isEmpty()&&option!=null&&inputKey.equals(optionInput)
                &&selected.equals(option.optString("route_hash"))){
            long amount=option.optLong("fare_preview",-1);
            double km=option.optDouble("distance_km",Double.NaN);
            int minutes=option.optInt("duration_minutes",0);
            if(amount>=0&&amount<=Integer.MAX_VALUE&&Double.isFinite(km)&&km>=0&&minutes>0)
                return new Preview(amount,km,minutes,Preview.OPTION);
        }
        if(policy==null)return null;
        boolean exact=key.equals(roadKey)&&now<roadUntil
                &&(selected.isEmpty()?automaticEligible:selected.equals(roadHash));
        if(!selected.isEmpty()&&!exact)return null;
        double km=exact?roadKm:directKm;
        long amount=InstantRideEstimate.estimate(policy,km,stops);
        if(amount<0||amount>Integer.MAX_VALUE)return null;
        return new Preview(amount,km,exact?roadMinutes:0,exact?Preview.ROAD:Preview.DIRECT);
    }
}
