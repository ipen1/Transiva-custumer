package com.transiva.app;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
public class SmartRoutingQuoteTest {
    private JSONObject fixture() throws Exception {
        return new JSONObject().put("route_profile","motor")
            .put("route_hash","0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef")
            .put("route_geometry",new JSONArray("[[120.1,-0.8],[120.11,-0.81],[120.12,-0.8]]"))
            .put("route_leg_ends",new JSONArray("[1]")).put("route_eta_low_confidence",true);
    }
    @Test public void checksProfileGeometryAndStops() throws Exception {
        SmartRoutingQuote q=SmartRoutingQuote.parse(fixture(),"motor",1);
        assertNotNull(q);assertTrue(q.etaUncertain);assertEquals(1,(int)q.legEnds.get(0));
        assertEquals(-0.8,q.points.getJSONArray(0).getDouble(0),0.00001);
        assertNull(SmartRoutingQuote.parse(fixture(),"car",1));
        assertNull(SmartRoutingQuote.parse(fixture(),"motor",0));
        assertNull(SmartRoutingQuote.parse(fixture().put("route_hash","invalid"),"motor",1));
    }
    @Test public void choiceNeverCrossesCoordinatesOrStopOrder() throws Exception {
        JSONArray stops=new JSONArray("[{\"latitude\":-0.81,\"longitude\":120.11}]");
        SmartRoutingQuote.Choice choice=new SmartRoutingQuote.Choice(()->1000L);
        String a=SmartRoutingQuote.key(-0.8,120.1,-0.8,120.12,stops);
        String b=SmartRoutingQuote.key(-0.8,120.12,-0.8,120.1,stops);
        choice.set(a,"route-a");assertEquals("route-a",choice.get(a));
        assertEquals("",choice.get(b));choice.clear();assertEquals("",choice.get(a));
    }
    @Test public void explicitChoiceExpiresAndCanBeCleared() {
        long[] now={1000L};
        SmartRoutingQuote.Choice choice=new SmartRoutingQuote.Choice(()->now[0]);
        choice.set("pins","route-a");
        now[0]+=299999L;
        assertEquals("route-a",choice.get("pins"));
        now[0]++;
        assertEquals("",choice.get("pins"));
        choice.set("pins","route-b");
        assertEquals("route-b",choice.get("pins"));
        choice.set("pins","");
        assertEquals("",choice.get("pins"));
    }
    @Test public void pendingLocalProbeExpiresAtFiveSecondsWithoutExtendingSameHash() throws Exception {
        long[] now={1000L};
        SmartRoutingQuote.Choice choice=new SmartRoutingQuote.Choice(()->now[0]);
        SmartRoutingQuote q=SmartRoutingQuote.parse(fixture().put("route_local_retry_pending",true),"motor",1);
        assertNotNull(q);
        choice.remember("pins",q);
        now[0]+=4999L;
        choice.remember("pins",q);
        assertEquals(q.hash,choice.get("pins"));
        now[0]++;
        assertEquals("",choice.get("pins"));
        choice.set("pins",q.hash);
        now[0]+=30000L;
        choice.remember("pins",q);
        assertEquals(q.hash,choice.get("pins"));
        now[0]+=270000L;
        assertEquals("",choice.get("pins"));
    }
    @Test public void ordinaryDetourStillExpiresAtTwentySeconds() throws Exception {
        long[] now={1000L};
        SmartRoutingQuote.Choice choice=new SmartRoutingQuote.Choice(()->now[0]);
        SmartRoutingQuote q=SmartRoutingQuote.parse(fixture().put("route_detour_detected",true),"motor",1);
        assertNotNull(q);
        choice.remember("pins",q);
        now[0]+=19999L;
        choice.remember("pins",q);
        assertEquals(q.hash,choice.get("pins"));
        now[0]++;
        assertEquals("",choice.get("pins"));
    }
    @Test public void verifiedLocalRouteRetainsNormalThreeMinuteTtl() throws Exception {
        long[] now={1000L};
        SmartRoutingQuote.Choice choice=new SmartRoutingQuote.Choice(()->now[0]);
        SmartRoutingQuote q=SmartRoutingQuote.parse(fixture().put("route_local_verified",true)
                .put("route_local_retry_pending",true).put("route_detour_detected",true),"motor",1);
        assertNotNull(q);
        choice.remember("pins",q);
        assertFalse(choice.armLocalRecovery("pins",q));
        now[0]+=179999L;
        choice.remember("pins",q);
        assertEquals(q.hash,choice.get("pins"));
        now[0]++;
        assertEquals("",choice.get("pins"));
    }
    @Test public void automaticRecoveryRunsTwiceForCurrentPinsAfterCacheExpiry() throws Exception {
        long[] now={1000L};
        SmartRoutingQuote.Choice choice=new SmartRoutingQuote.Choice(()->now[0]);
        SmartRoutingQuote q=SmartRoutingQuote.parse(fixture().put("route_local_retry_pending",true),"motor",1);
        assertNotNull(q);
        choice.remember("pins",q);
        assertTrue(choice.armLocalRecovery("pins",q));
        assertFalse(choice.armLocalRecovery("pins",q));
        now[0]+=8000L;
        assertEquals("",choice.get("pins"));
        assertFalse(choice.beginLocalRecovery("different-pins",q));
        assertTrue(choice.beginLocalRecovery("pins",q));
        assertFalse(choice.beginLocalRecovery("pins",q));
        choice.remember("pins",q);
        assertTrue(choice.armLocalRecovery("pins",q));
        assertEquals(18000L,choice.recoveryDelayMs());
        assertTrue(choice.beginLocalRecovery("pins",q));
        choice.remember("pins",q);
        assertFalse(choice.armLocalRecovery("pins",q));
        choice.remember("different-pins",q);
        assertTrue(choice.armLocalRecovery("different-pins",q));
    }
    @Test public void manualChoiceCannotBeOverriddenByScheduledRecovery() throws Exception {
        long[] now={1000L};
        SmartRoutingQuote.Choice choice=new SmartRoutingQuote.Choice(()->now[0]);
        SmartRoutingQuote q=SmartRoutingQuote.parse(fixture().put("route_local_retry_pending",true),"motor",1);
        assertNotNull(q);
        choice.remember("pins",q);
        assertTrue(choice.armLocalRecovery("pins",q));
        choice.set("pins",q.hash);
        now[0]+=8000L;
        assertFalse(choice.beginLocalRecovery("pins",q));
        assertFalse(choice.armLocalRecovery("pins",q));
        assertEquals(q.hash,choice.get("pins"));
    }
}
