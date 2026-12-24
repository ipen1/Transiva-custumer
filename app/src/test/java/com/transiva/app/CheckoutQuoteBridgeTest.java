package com.transiva.app;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
public class CheckoutQuoteBridgeTest {
    @Test public void retryOnlyApprovedReadOrQuoteEndpoints(){
        JSONObject body=new JSONObject();
        assertTrue(TransivaHttpRepository.isQuoteEndpoint("https://transiva.my.id/server/ride_payment_quote.php",body));
        assertTrue(TransivaHttpRepository.isQuoteEndpoint("https://transiva.my.id/server/calculatePickupOngkir.php?waypoints=x",null));
        assertFalse(TransivaHttpRepository.isQuoteEndpoint("https://transiva.my.id/server/createOrder.php",body));
        assertFalse(TransivaHttpRepository.isQuoteEndpoint("https://transiva.my.id/server/create_pickup_order.php",body));
        assertFalse(TransivaHttpRepository.isQuoteEndpoint("https://transiva.my.id.evil.test/server/ride_payment_quote.php",body));
    }
    @Test public void onlyTypedTransientRouteFailuresAreRecovered()throws Exception{
        for(String code:new String[]{"ROUTE_BUSY","ROUTE_PROVIDER_UNAVAILABLE","ROUTE_CACHE_UNAVAILABLE"})
            assertTrue(TransivaHttpRepository.isTransientQuote(new JSONObject().put("error_code",code)));
        for(String code:new String[]{"ROUTE_NO_ROAD","PROFILE_INVALID","QUOTE_PRICE_CHANGED","RATE_LIMIT"})
            assertFalse(TransivaHttpRepository.isTransientQuote(new JSONObject().put("error_code",code)));
    }
}
