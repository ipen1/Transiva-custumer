package com.transiva.app;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Set;

/** Read-only UI adapter. Preserves Barber's raw state and separates its numeric ids from trip ids. */
final class CustomerBarberHistory {
    private CustomerBarberHistory() {}
    static boolean isBarber(JSONObject order) {
        return order != null && "barber_orders".equals(order.optString("source"));
    }
    static List<JSONObject> fromResponse(JSONArray rows) throws org.json.JSONException {
        List<JSONObject> result = new ArrayList<>();
        Set<Long> ids = new HashSet<>();
        for (int i=0; i<rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null || row.optLong("id") <= 0 || !ids.add(row.optLong("id"))) continue;
            JSONObject order = new JSONObject(row.toString());
            order.put("source","barber_orders");
            order.put("order_type","barber");
            order.put("order_id","BARBER-" + row.optLong("id"));
            order.put("restaurant_name", CustomerCommonFormatters.firstStrict(row.optString("name"), "Barbershop"));
            order.put("total_amount",row.optDouble("base_price",0)+row.optDouble("fee",0));
            result.add(order);
        }
        return result;
    }
    static void replaceBarber(List<JSONObject> target,List<JSONObject> fresh) {
        for (int i=target.size()-1;i>=0;i--) if (isBarber(target.get(i))) target.remove(i);
        target.addAll(fresh);
        sort(target);
    }
    static void replaceRegular(List<JSONObject> target,List<JSONObject> fresh) {
        for (int i=target.size()-1;i>=0;i--) if (!isBarber(target.get(i))) target.remove(i);
        for (JSONObject row : fresh) if (!isBarber(row)) target.add(row);
        sort(target);
    }
    private static void sort(List<JSONObject> rows) {
        java.util.Collections.sort(rows, (a,b) -> date(b).compareTo(date(a)));
    }
    private static String date(JSONObject row) {
        return CustomerCommonFormatters.firstStrict(row.optString("created_at"),row.optString("order_date"),
                row.optString("date"),row.optString("updated_at"),"").replace('T',' ');
    }
}
