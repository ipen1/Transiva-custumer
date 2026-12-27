package com.transiva.app;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class RideFareBridgeV84Test {
    private static final String LOCAL="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String DEFAULT="bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
    private JSONObject rule() throws Exception {
        return new JSONObject().put("pricing_model","linear").put("min_price",8000)
                .put("base_fare",5000).put("price_per_km",2000).put("rounding_step",500)
                .put("stop_fee",2000).put("max_stops",4).put("rain_surcharge",0);
    }
    private JSONObject local()throws Exception{
        return new JSONObject().put("success",true).put("route_hash",LOCAL).put("distance_km",5.5)
            .put("duration_minutes",17).put("price",16000).put("price_guaranteed",true)
            .put("quote_token",DEFAULT).put("quote_valid_for_seconds",300)
            .put("route_options",new JSONArray().put(new JSONObject().put("route_hash",DEFAULT)
                    .put("fare_preview",24000).put("distance_km",9.4).put("duration_minutes",21)));
    }
    @Test public void modelNeverPretendsToBeRoad()throws Exception{
        RideFareBridgeV84 e=new RideFareBridgeV84();
        RideFareBridgeV84.Preview p=e.preview("pins","cash","",rule(),3,0,1,false);
        assertEquals(12500,p.amount);assertEquals(RideFareBridgeV84.MODEL,p.source);assertEquals(0,p.minutes);
    }
    @Test public void localAndAlternativeAreSeparate()throws Exception{
        RideFareBridgeV84 e=new RideFareBridgeV84();e.remember("pins","cash","",local(),true,1);
        assertEquals(16000,e.preview("pins","cash","",rule(),3,0,2,false).amount);
        assertEquals(24000,e.preview("pins","cash",DEFAULT,null,3,0,2,false).amount);
        assertNull(e.preview("pins","voucher",DEFAULT,null,3,0,2,false));
        assertNull(e.preview("pins","cash",DEFAULT,null,3,0,2,true));
        assertNull(e.preview("pins","cash",DEFAULT,null,3,0,20001,false));
        assertEquals(RideFareBridgeV84.ROAD,e.preview("pins","cash","",rule(),3,0,20001,false).source);
        e.clear();assertNull(e.preview("pins","cash",LOCAL,null,3,0,2,false));
    }
    @Test public void preparedIsDisplayOnlyAndShortLived()throws Exception{
        RideFareBridgeV84 e=new RideFareBridgeV84();
        JSONObject prep=new JSONObject().put("success",true).put("fare_prepared",true).put("fare_bridge_version",84)
                .put("route_only",true).put("route_hash",LOCAL).put("distance_km",5.5)
                .put("duration_minutes",17).put("fare_preview",15500).put("valid_for_seconds",15);
        e.remember("pins","cash","",prep,true,1);
        assertEquals(15500,e.preview("pins","cash","",null,3,0,2,false).amount);
        assertNull(e.preview("pins","cash","",null,3,0,15001,false));
        assertNull(e.preview("pins","cash",DEFAULT,null,3,0,2,false));
        assertNull(e.preview("reverse","reverse-cash","",null,3,0,2,false));
        e.clear();e.remember("pins","cash","",prep,false,1);
        assertNull(e.preview("pins","cash","",null,3,0,2,false));
    }
    @Test public void cannotReuseMismatchedChoiceOrToken()throws Exception{
        RideFareBridgeV84 e=new RideFareBridgeV84();
        e.remember("pins","cash",DEFAULT,local(),false,1);
        assertNull(e.preview("pins","cash",DEFAULT,null,3,0,2,false));
        JSONObject bad=local();bad.remove("quote_token");
        e.remember("pins","cash","",bad,true,1);
        assertNull(e.preview("pins","cash","",null,3,0,2,false));
    }
}
