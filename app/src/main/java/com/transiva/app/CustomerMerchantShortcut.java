package com.transiva.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;
import org.json.JSONObject;

final class CustomerMerchantShortcut {
    private CustomerMerchantShortcut() {}

    static void show(Context context,String name,String type,JSONObject shop,boolean barberDirectory) {
        int id=shop.optInt("id");
        if(id<=0)return;
        int artwork=CustomerMerchantMarker.resource(type);
        if(artwork==R.drawable.map_merchant_barber && barberDirectory){
            CustomerBarberCard.show(context,name,shop,true);
            return;
        }
        String bio=shop.optString("bio","").trim();
        new TransivaAlertDialogBuilder(context).setTitle(name)
                .setMessage(bio.isEmpty()?type:bio).setNegativeButton("Tutup",null)
                .setPositiveButton("Lihat detail",(d,w)->{
                    if(artwork==R.drawable.map_merchant_barber) openBarber(context,id);
                    else if(artwork==R.drawable.map_merchant_food) context.startActivity(
                            new Intent(context,TransFoodActivity.class).putExtra("story_restaurant_id",id)
                                    .putExtra("story_restaurant_name",name));
                    else openShop(context,id);
                }).show();
    }

    static void openBarber(Context context,int id) {
        context.startActivity(new Intent(context,TransBarberProfileActivity.class).putExtra("outlet",id));
    }

    private static void openShop(Context context,int id) {
        if (!(context instanceof Activity)) return;
        Activity activity=(Activity)context;
        CustomerLifecycleNetworkScope scope=new CustomerLifecycleNetworkScope();
        scope.execute(() -> {
            JSONObject store=null;
            try { store=TransivaHttpRepository.getJsonOnce(context,
                    ApiConfig.server("transshop_catalog.php")+"?mode=outlet&outlet="+id,8000).optJSONObject("store"); }
            catch(Exception ignored){}
            JSONObject result=store;
            activity.runOnUiThread(() -> {
                if(activity.isFinishing()||activity.isDestroyed())return;
                if(result==null)Toast.makeText(context,"Profil toko belum dapat dibuka.",Toast.LENGTH_SHORT).show();
                else activity.startActivity(new Intent(context,TransShopStoreActivity.class)
                        .putExtra("store_json",result.toString()).putExtra("paged_catalog",true));
            });
        }, () -> activity.runOnUiThread(() -> Toast.makeText(context,"Coba lagi.",Toast.LENGTH_SHORT).show()));
    }
}
