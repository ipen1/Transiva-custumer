package com.transiva.app;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class CustomerBarberHistoryTest {
    private JSONObject barber(long id, String status, String date) throws Exception {
        return new JSONObject().put("id",id).put("status",status).put("restaurant_id",42)
            .put("name","Lia").put("package_name","Haircut").put("created_at",date)
            .put("base_price",15000).put("fee",1000);
    }
    @Test public void preservesRawStatusAndSeparatesIdentifiers() throws Exception {
        JSONObject raw = barber(9,"accepted","2026-12-18 08:00:00");
        List<JSONObject> list = CustomerBarberHistory.fromResponse(new JSONArray().put(raw).put(raw));
        assertEquals(1,list.size());
        JSONObject normalized = list.get(0);
        assertEquals("accepted", normalized.optString("status"));
        assertEquals("BARBER-9", normalized.optString("order_id"));
        assertEquals(9,normalized.optLong("id"));
        assertEquals("TransBarber", CustomerHistoryPolicy.serviceName(normalized));
        assertEquals(16000, CustomerHistoryFormatter.orderPrice(normalized),0.01);
        assertFalse(raw.has("source"));
        assertEquals("Lia",normalized.optString("restaurant_name"));
    }
    @Test public void allBarberStatusesPartitionAndCount() throws Exception {
        JSONArray data = new JSONArray();
        for (String status : Arrays.asList("pending","accepted","finished","declined","cancelled"))
            data.put(barber(data.length()+1,status,"2026-12-18 08:00:00"));
        List<JSONObject> rows = CustomerBarberHistory.fromResponse(data);
        assertEquals(2,CustomerHistoryPolicy.serviceCount(rows,"barber",true));
        assertEquals(3,CustomerHistoryPolicy.serviceCount(rows,"barber",false));
        assertEquals("barber",CustomerHistoryPolicy.orderedServiceKeys(rows,true).get(0));
    }
    @Test public void independentRefreshNeverDropsOtherSourceOrDuplicatesNumericId() throws Exception {
        JSONObject ride = new JSONObject().put("id",9).put("source","orders").put("status","driver_accepted")
            .put("created_at","2026-12-17 07:00:00");
        List<JSONObject> target = new ArrayList<>();
        CustomerBarberHistory.replaceRegular(target,Arrays.asList(ride));
        CustomerBarberHistory.replaceBarber(target,CustomerBarberHistory.fromResponse(
            new JSONArray().put(barber(9,"accepted","2026-12-18 08:00:00"))));
        assertEquals(2,target.size());
        assertTrue(CustomerBarberHistory.isBarber(target.get(0)));
        CustomerBarberHistory.replaceRegular(target,Arrays.asList(ride));
        assertEquals(2,target.size());
        CustomerBarberHistory.replaceBarber(target,CustomerBarberHistory.fromResponse(
            new JSONArray().put(barber(9,"finished","2026-12-18 08:00:00"))));
        assertEquals("finished",target.get(0).optString("status"));
        assertEquals("driver_accepted",target.get(1).optString("status"));
        CustomerBarberHistory.replaceBarber(target,new ArrayList<>());
        assertEquals(1,target.size());
        assertSame(ride,target.get(0));
    }
}
