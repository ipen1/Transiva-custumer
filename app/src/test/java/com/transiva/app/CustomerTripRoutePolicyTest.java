package com.transiva.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class CustomerTripRoutePolicyTest {
    @Test public void visualProfiles(){
        assertTrue(CustomerTripRoutePolicy.usesSharedProfile("orders","Trans Simpel"));
        assertTrue(CustomerTripRoutePolicy.usesSharedProfile("pickup_orders","other"));
        assertFalse(CustomerTripRoutePolicy.usesSharedProfile("orders","TransFood"));
        assertEquals("motor",CustomerTripRoutePolicy.visualProfile("legacy","motor"));
        assertEquals("car",CustomerTripRoutePolicy.visualProfile("legacy","mobil"));
        assertFalse(CustomerTripRoutePolicy.pendingStop("cancelled"));
        assertFalse(CustomerTripRoutePolicy.pendingStop("skipped"));
        assertTrue(CustomerTripRoutePolicy.pendingStop("pending"));
    }
}
