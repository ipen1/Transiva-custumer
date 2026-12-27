package com.transiva.app;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class RideFarePreviewEngineV83Test {
    private static final String H="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private JSONObject rule() throws Exception {
        return new JSONObject().put("pricing_model","linear").put("min_price",8000)
                .put("base_fare",5000).put("price_per_km",2000).put("rounding_step",500)
                .put("stop_fee",2000).put("max_stops",4).put("rain_surcharge",0);
    }
    @Test public void initialEstimateBeforeRoute() throws Exception{
        RideFarePreviewEngineV83 e=new RideFarePreviewEngineV83();
        RideFarePreviewEngineV83.Preview p=e.preview("pins","","fare",null,"",rule(),3.0,0,1L);
        assertEquals(11000,p.amount);assertEquals(RideFarePreviewEngineV83.Preview.DIRECT,p.source);
        assertEquals(0,p.minutes);
    }
    @Test public void exactRoadWinsOnlyForMatchingPins() throws Exception{
        RideFarePreviewEngineV83 e=new RideFarePreviewEngineV83();e.remember("pins",H,5.5,17,true,1L);
        assertEquals(16000,e.preview("pins","","fare",null,"",rule(),3.0,0,2L).amount);
        assertEquals(11000,e.preview("other","","fare",null,"",rule(),3.0,0,2L).amount);
        assertEquals(11000,e.preview("pins","","fare",null,"",rule(),3.0,0,60001L).amount);
    }
    @Test public void exactManualPreviewDoesNotRequirePolicy() throws Exception{
        RideFarePreviewEngineV83 e=new RideFarePreviewEngineV83();
        JSONObject o=new JSONObject().put("route_hash",H).put("distance_km",9.4).put("duration_minutes",21).put("fare_preview",24000);
        assertEquals(24000,e.preview("pins",H,"fare",o,"fare",null,3.0,0,1L).amount);
        assertNull(e.preview("pins",H,"new-fare",o,"fare",rule(),3.0,0,1L));
        assertNull(e.preview("pins","","fare",null,"",null,3.0,0,1L));
    }
}
