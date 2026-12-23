package com.transiva.app;

import java.text.NumberFormat;
import java.util.Locale;
import org.json.JSONObject;

/** Format only server-authoritative totals; never derive a bill on device. */
final class SimpelFarePresentation {
    private SimpelFarePresentation() {}
    static String rupiah(long value) {
        return "Rp "+NumberFormat.getIntegerInstance(new Locale("id","ID")).format(value);
    }
    static String payment(JSONObject route) {
        String label=route.optString("payment_label","Tunai");
        return " · "+(label.isEmpty()?"Tunai":label);
    }
    static String summary(JSONObject route, String kind, boolean ordered, JSONObject foodQuote) {
        long total=route.optLong("total");
        if (total<=0) return "";
        JSONObject parts=ordered?route:foodQuote;
        if ("food".equals(kind) && parts!=null && parts.has("delivery_fee") && parts.has("food_total")) {
            return "Makanan "+rupiah(parts.optLong("food_total"))+" · Ongkir "+rupiah(parts.optLong("delivery_fee"))+
                    (parts.optLong("voucher_discount")>0?"\nDiskon "+rupiah(parts.optLong("voucher_discount")):"")+
                    "\nTotal "+rupiah(total)+payment(route);
        }
        return ("shop".equals(kind)?"Ongkir":ordered?"Total":"Estimasi")+" "+rupiah(total)+payment(route);
    }
    static String proposal(JSONObject p,long total,long requested) {
        String label="pickup".equals(p.optString("point_kind"))?"Jemput":
                "delivery".equals(p.optString("point_kind"))?"Tujuan":"Singgah";
        String distance=p.has("new_km")&&!p.isNull("new_km")?
                String.format(new Locale("id","ID"),"%.1f → %.1f km",p.optDouble("old_km"),p.optDouble("new_km")):"";
        return label+" baru · "+p.optString("address")+
                "\n"+(distance.isEmpty()?"":distance+" · ")+"Tambahan "+rupiah(Math.max(0,requested-total))+
                "\nTotal "+rupiah(requested)+" · Menunggu persetujuan";
    }
}
