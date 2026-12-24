package com.transiva.app;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
public class InstantRideEstimateTest {
    private JSONObject policy()throws Exception{return new JSONObject().put("pricing_model","tiered")
            .put("min_price",5000).put("base_km",2).put("mid_to_km",5)
            .put("mid_price_per_km",2000).put("next_price_per_km",3000)
            .put("max_stops",2).put("stop_fee",1500).put("rain_surcharge",1000);}
    @Test public void tieredStopAndRainFees()throws Exception{
        assertEquals(6000,InstantRideEstimate.estimate(policy(),2,0));
        assertEquals(11500,InstantRideEstimate.estimate(policy(),3.1,1));
        assertEquals(18000,InstantRideEstimate.estimate(policy(),5.1,2));
        assertEquals(-1,InstantRideEstimate.estimate(policy(),5,3));
        assertEquals(-1,InstantRideEstimate.estimate(policy(),Double.NaN,0));
    }
    @Test public void linearRounding()throws Exception{
        JSONObject p=policy().put("pricing_model","linear").put("base_fare",3000)
                .put("price_per_km",1500).put("rounding_step",500);
        assertEquals(10500,InstantRideEstimate.estimate(p,4.1,0));
    }
    @Test public void visitsAllStopsInOrder()throws Exception{
        JSONArray w=new JSONArray().put(new JSONObject().put("latitude",-.80).put("longitude",120.13))
                .put(new JSONObject().put("latitude",-.80).put("longitude",120.11));
        double direct=InstantRideEstimate.directKm(-.8,120.1,-.8,120.15,new JSONArray());
        double stopped=InstantRideEstimate.directKm(-.8,120.1,-.8,120.15,w);
        assertTrue(stopped>direct);
        assertTrue(Double.isNaN(InstantRideEstimate.directKm(-.8,120.1,-.8,120.15,new JSONArray().put(new JSONObject()))));
    }
    @Test public void sendAddsExtrasAndRoundsBeforeStopAndRain()throws Exception{
        assertEquals(17500,InstantRideEstimate.estimateSend(policy(),3.1,1,"medium",true));
    }
}
