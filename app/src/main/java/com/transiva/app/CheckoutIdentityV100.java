package com.transiva.app;
import java.util.Locale;
/** Quote keys are not address labels. No change to price or order payload. */
final class CheckoutIdentityV100 {
    private CheckoutIdentityV100(){}
    static String pickup(boolean car,double lat,double lng){
        return String.format(Locale.US,"%s|%.7f|%.7f",car?"Transcar":"Transbike",lat,lng);
    }
    static String fare(String route,boolean car,String payment,String priceMode,String voucher){
        return route+"|"+(car?"car":"motor")+"|"+payment+"|"+priceMode+"|"+voucher.trim().toUpperCase(Locale.US);
    }
}
