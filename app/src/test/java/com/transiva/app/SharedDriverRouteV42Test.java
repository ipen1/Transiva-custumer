package com.transiva.app;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
public class SharedDriverRouteV42Test {
    private JSONObject fixture()throws Exception{return new JSONObject("{\"routes\":[{\"distance\":222,\"duration\":60,\"geometry\":{\"coordinates\":[[120.1,-0.8],[120.101,-0.8],[120.102,-0.8]]},\"legs\":[{\"steps\":[{\"distance\":111,\"duration\":10},{\"distance\":111,\"duration\":50}]}]}]}");}
    @Test public void trimsGeometryAndKeepsStepEta()throws Exception{
        SharedDriverRouteV42.Remaining r=SharedDriverRouteV42.remaining(fixture(),-.8,120.101);
        assertNotNull(r);assertEquals(111,r.meters,1);assertEquals(50,r.seconds,1);
        assertEquals(-.8,r.points.getJSONArray(0).getDouble(0),.00001);
    }
    @Test public void rejectsFarOrInvalidGps()throws Exception{
        assertNull(SharedDriverRouteV42.remaining(fixture(),-.81,120.101));
        assertNull(SharedDriverRouteV42.remaining(fixture(),Double.NaN,120.1));
        assertNull(SharedDriverRouteV42.remaining(null,-.8,120.1));
    }
}
