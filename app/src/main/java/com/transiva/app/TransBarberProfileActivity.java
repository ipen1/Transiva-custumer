package com.transiva.app;

import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Button;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;
import java.util.UUID;

public final class TransBarberProfileActivity extends CustomerAdaptiveActivity {
    private final CustomerLifecycleNetworkScope network=new CustomerLifecycleNetworkScope();
    private final Handler main=new Handler(Looper.getMainLooper());
    private LinearLayout panel;
    private int outlet;
    private boolean busy;
    private String pendingKey="", pendingRequest="";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        outlet=getIntent().getIntExtra("outlet",0);
        if(outlet<=0){finish();return;}
        if(state!=null){pendingKey=state.getString("booking_key","");pendingRequest=state.getString("booking_id","");}
        ScrollView scroll=new ScrollView(this);
        panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18),dp(14),dp(18),dp(24));
        scroll.addView(panel);setContentView(scroll);
        load();
    }

    static String url(String mode,int id) { return ApiConfig.server("transbarber.php")+"?mode="+mode+"&outlet="+id; }
    static String price(int amount) { return "Rp"+String.format(new Locale("id","ID"),"%,d",amount); }

    private void load() {
        panel.removeAllViews();
        panel.addView(button("Kembali",this::finish));
        panel.addView(label("Memuat profil TransBarber…",15,false));
        read("profile",data -> {
            if(!data.optBoolean("success")){retry(data);return;}
            JSONObject shop=data.optJSONObject("shop");
            panel.removeAllViews();panel.addView(button("Kembali",this::finish));
            String portrait=shop.optString("banner","");
            if(!portrait.isEmpty()){
                ImageView avatar=new ImageView(this);
                panel.addView(avatar,new LinearLayout.LayoutParams(dp(94),dp(72)));
                TransShopImages.load(avatar,portrait);
            }
            panel.addView(label(shop.optString("name","TransBarber"),26,true));
            if(shop.optInt("review_count")>0) panel.addView(label(String.format(new Locale("id","ID"),"★ %.1f",shop.optDouble("rating")),15,true));
            else panel.addView(label("Belum ada ulasan",13,false));
            String bio=shop.optString("bio");if(!bio.isEmpty())panel.addView(label(bio,15,false));
            panel.addView(button("Pesanan saya",this::orders));
            if(Double.isFinite(shop.optDouble("latitude"))&&Double.isFinite(shop.optDouble("longitude"))){
                panel.addView(button("Naik TransRide ke Barbershop",()->startActivity(
                        new android.content.Intent(this,TransRideActivity.class)
                                .putExtra("smart_favorite",true)
                                .putExtra("smart_destination_lat",shop.optDouble("latitude"))
                                .putExtra("smart_destination_lng",shop.optDouble("longitude"))
                                .putExtra("smart_destination_label",shop.optString("name")))));
            }
            panel.addView(label("Paket perawatan",20,true));
            JSONArray packages=data.optJSONArray("packages");
            if(packages==null||packages.length()==0)panel.addView(label("Paket belum tersedia.",14,false));
            else for(int i=0;i<packages.length();i++){
                JSONObject item=packages.optJSONObject(i);if(item==null)continue;
                String photo=item.optString("image_url");if(!photo.isEmpty()){
                    ImageView image=new ImageView(this);image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    panel.addView(image,new LinearLayout.LayoutParams(-1,dp(104)));
                    TransShopImages.load(image,photo);
                }
                panel.addView(label(item.optString("name"),17,true));
                panel.addView(label(price(item.optInt("total"))+" · termasuk biaya layanan "+price(data.optInt("fee")),14,false));
                panel.addView(button("Pilih paket",()->choose(item)));
            }
            CustomerAppSettings.apply(this);
        });
    }

    private void choose(JSONObject item) {
        if(busy)return;
        new TransivaAlertDialogBuilder(this).setTitle(item.optString("name"))
                .setItems(new String[]{"Datang ke Barbershop","Panggil Barber ke Lokasi"},(d,w)->confirm(item,w==1))
                .setNegativeButton("Batal",null).show();
    }

    private void confirm(JSONObject item,boolean home) {
        AlertDialog.Builder dialog=new TransivaAlertDialogBuilder(this)
                .setTitle(home?"Panggil Barber ke Lokasi":"Datang ke Barbershop")
                .setMessage("Total "+price(item.optInt("total"))+" · bayar saat layanan. Tunggu konfirmasi barber.");
        EditText address=new EditText(this);
        if(home){
            address.setHint("Alamat lengkap dan patokan");
            address.setFilters(new InputFilter[]{new InputFilter.LengthFilter(240)});
            address.setText(DeliveryAddressGate.address(this));dialog.setView(address);
        }
        dialog.setNegativeButton("Batal",null).setPositiveButton("Kirim permintaan",(d,w)->{
            String location=home?address.getText().toString().trim():"";
            if(home&&location.isEmpty()){toast("Isi alamat lengkap.");confirm(item,true);return;}
            book(item,home?"home":"studio",location);
        }).show();
    }

    private void book(JSONObject item,String mode,String address) {
        if(busy)return;
        String key=item.optInt("slot")+"|"+item.optInt("total")+"|"+mode+"|"+address;
        if(!pendingKey.equals(key)){pendingKey=key;pendingRequest=UUID.randomUUID().toString();}
        final String request=pendingRequest;
        busy=true;
        network.execute(()->{
            JSONObject result=new JSONObject();
            try{
                JSONObject payload=new JSONObject().put("request_id",request).put("slot",item.optInt("slot"))
                        .put("total",item.optInt("total")).put("order_mode",mode).put("address",address);
                result=TransivaHttpRepository.postJson(this,url("customer",outlet),payload,11000);
            }catch(Exception ignored){}
            JSONObject response=result;
            network.post(main,()->{
                busy=false;
                if(response.optBoolean("success")){
                    pendingKey="";pendingRequest="";
                    toast("Permintaan dikirim.");orders();
                }else toast(response.optString("message","Hasil belum dikonfirmasi. Ulangi permintaan yang sama."));
            });
        },()->network.post(main,()->{busy=false;toast("Sistem sedang sibuk.");}));
    }

    private void orders() {
        read("customer",data->{
            if(!data.optBoolean("success")){toast(data.optString("message","Pesanan belum dapat dimuat."));return;}
            JSONArray orders=data.optJSONArray("orders");StringBuilder lines=new StringBuilder();
            java.util.List<JSONObject> unrated=new java.util.ArrayList<>();
            if(orders!=null)for(int i=0;i<orders.length();i++){
                JSONObject row=orders.optJSONObject(i);if(row==null)continue;
                if(lines.length()>0)lines.append("\n\n");
                lines.append("#").append(row.optLong("id")).append(" · ").append(row.optString("package_name"))
                        .append("\n").append(status(row.optString("status"))).append(" · ")
                        .append(price(row.optInt("base_price")+row.optInt("fee")));
                if("finished".equals(row.optString("status"))&&row.optInt("rating")==0)unrated.add(row);
            }
            AlertDialog.Builder dialog=new TransivaAlertDialogBuilder(this).setTitle("Pesanan saya")
                    .setMessage(lines.length()==0?"Belum ada pesanan.":lines.toString())
                    .setPositiveButton("Tutup",null);
            if(!unrated.isEmpty())dialog.setNeutralButton("Beri rating",(d,w)->chooseRating(unrated));
            dialog.show();
        });
    }

    private void chooseRating(java.util.List<JSONObject> orders) {
        String[] names=new String[orders.size()];
        for(int i=0;i<names.length;i++)names[i]="#"+orders.get(i).optLong("id")+" · "+orders.get(i).optString("package_name");
        new TransivaAlertDialogBuilder(this).setTitle("Pilih pesanan").setItems(names,(d,w)->{
            long id=orders.get(w).optLong("id");
            new TransivaAlertDialogBuilder(this).setTitle("Beri rating Barber")
                    .setItems(new String[]{"1 bintang","2 bintang","3 bintang","4 bintang","5 bintang"},(v,r)->rate(id,r+1)).show();
        }).setNegativeButton("Batal",null).show();
    }

    private void rate(long id,int rating) {
        network.execute(()->{
            String feedback="Rating belum dapat dikirim.";
            try{
                JSONObject payload=new JSONObject().put("action","rate").put("order_id",id).put("rating",rating);
                feedback=TransivaHttpRepository.postJson(this,url("customer",outlet),payload,8500)
                        .optString("message",feedback);
            }catch(Exception ignored){}
            String result=feedback;network.post(main,()->toast(result));
        },()->network.post(main,()->toast("Sistem sedang sibuk.")));
    }

    private interface ProfileResponse {
        void onResult(JSONObject response);
    }

    private void read(String mode, ProfileResponse ui) {
        network.execute(()->{
            JSONObject result=new JSONObject();
            try{result=TransivaHttpRepository.getJsonOnce(this,url(mode,outlet),8500);}catch(Exception ignored){}
            JSONObject delivered=result;network.post(main,()->ui.onResult(delivered));
        },()->network.post(main,()->ui.onResult(new JSONObject())));
    }
    private void retry(JSONObject result){panel.addView(label(result.optString("message","Profil belum dapat dimuat."),14,false));panel.addView(button("Coba lagi",this::load));}
    private void toast(String text){android.widget.Toast.makeText(this,text,android.widget.Toast.LENGTH_SHORT).show();}
    private TextView label(String title,int size,boolean bold){
        TextView view=new TextView(this);view.setText(title);view.setTextSize(size);view.setTextColor(0xff311657);
        if(bold)view.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        view.setPadding(0,dp(5),0,dp(5));return view;
    }
    private Button button(String title,Runnable action){
        Button view=new Button(this);view.setText(title);view.setAllCaps(false);view.setMinHeight(dp(48));
        view.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff703ac0));view.setTextColor(Color.WHITE);
        view.setOnClickListener(v->action.run());return view;
    }
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    static String status(String raw){
        switch(raw){case "accepted":return "Diterima";case "declined":return "Ditolak";case "finished":return "Selesai";case "cancelled":return "Dibatalkan";default:return "Menunggu konfirmasi";}
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);state.putString("booking_key",pendingKey);state.putString("booking_id",pendingRequest);
    }
    @Override protected void onDestroy(){network.destroy();super.onDestroy();}
}
