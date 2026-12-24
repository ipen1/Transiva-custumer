package com.transiva.app;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
public class RideFarePreviewCacheTest {
    @Test public void exactOrderedSegmentsAndExpiry() throws Exception {
        RideFarePreviewCache c=new RideFarePreviewCache(); JSONArray stops=new JSONArray().put(new JSONObject().put("latitude",-.8).put("longitude",120.12));
        c.remember("motor",-.8,120.1,-.8,120.15,stops,new JSONArray().put(2.5).put(3.7),1000);
        assertTrue(Math.abs(c.distance("motor",-.8,120.1,-.8,120.15,stops,1001)-6.2)<.00001);
        assertTrue(Math.abs(c.distance("motor",-.8,120.1,-.8,120.12,new JSONArray(),1001)-2.5)<.00001);
        assertTrue(Double.isNaN(c.distance("car",-.8,120.1,-.8,120.15,stops,1001)));
        assertTrue(Double.isNaN(c.distance("motor",-.8,120.10001,-.8,120.15,stops,1001)));
        assertTrue(Double.isNaN(c.distance("motor",-.8,120.15,-.8,120.1,stops,1001)));
        assertTrue(Double.isNaN(c.distance("motor",-.8,120.1,-.8,120.15,stops,121000)));
    }
}
