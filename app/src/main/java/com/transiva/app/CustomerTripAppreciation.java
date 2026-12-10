package com.transiva.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Appreciation for the driver assigned to a finished, customer-owned order. */
final class CustomerTripAppreciation {
    private static final int[] TIPS = {2000, 5000, 10000, 20000, 50000};
    private static final int BLUE = 0xff0e65dc, GOLD = 0xffbd7800;
    private final Activity activity;
    private final String orderId, source;
    private final Dialog dialog;
    private final CustomerLifecycleNetworkScope network = new CustomerLifecycleNetworkScope();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Button[] stars = new Button[5];
    private final ImageView photo;
    private final TextView name, reputation, note;
    private final Button rating, tip, close;
    private final EditText review;
    private final Runnable onDone;
    private final boolean dark;
    private final int ink, secondary;
    private boolean food, busy, canTip, tipStatusKnown;
    private int selected, saved, sent;
    private long balance;

    CustomerTripAppreciation(Activity activity, String orderId, String source, JSONObject order,
                             JSONObject driver, String fallbackName, String fallbackPhoto) {
        this(activity,orderId,source,order,driver,fallbackName,fallbackPhoto,null,null);
    }

    CustomerTripAppreciation(Activity activity, String orderId, String source, JSONObject order,
                             JSONObject driver, String fallbackName, String fallbackPhoto,
                             LinearLayout container, Runnable onDone) {
        this.onDone=onDone;
        this.activity = activity;
        this.orderId = orderId;
        this.source = source != null && source.contains("pickup") ? "pickup_orders" : "orders";
        food = orderId.startsWith("FG-") || FoodOrderDecision.isFood(null, orderId)
                || "food".equalsIgnoreCase(order.optString("order_type"))
                || "transfood".equalsIgnoreCase(order.optString("order_type"));
        saved = food ? 0 : order.optInt("rating");
        dark = CustomerAppSettings.isDarkMode(activity);
        ink = dark ? 0xfff0f6ff : 0xff122949;
        secondary = dark ? 0xffaec3df : 0xff4b6480;
        dialog = container==null?new Dialog(activity):null;
        if (dialog!=null) {
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            dialog.setOnDismissListener(ignored -> network.destroy());
        }
        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setBackground(shape(dark ? 0xff17263c : Color.WHITE, 24));
        scroll.setClipToOutline(true);
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(dp(18), dp(18), dp(18), dp(12));
        scroll.addView(content);

        TextView title = text("Pesanan selesai", 23, ink, true);
        add(content, title, 0);
        add(content, text("Terima kasih sudah menggunakan Transiva", 13, secondary, false), 3);
        photo = new ImageView(activity);
        photo.setContentDescription("Foto driver");
        photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photo.setBackground(shape(dark ? 0xff253b55 : 0xffeaf3ff, 21));
        photo.setClipToOutline(true);
        LinearLayout.LayoutParams avatar = new LinearLayout.LayoutParams(dp(66), dp(66));
        avatar.topMargin = dp(14);
        content.addView(photo, avatar);
        name = text(CallPeerIdentity.first(driver.optString("name"), fallbackName,
                order.optString("driver_name"), "Driver Transiva"), 18, ink, true);
        add(content, name, 7);
        reputation = text("", 13, dark ? 0xffffcf76 : 0xff925600, true);
        add(content, reputation, 2);
        bindProfile("", CallPeerIdentity.first(CustomerDriverIdentity.portrait(driver, order, order), fallbackPhoto),
                driver.optDouble("rating", order.optDouble("driver_rating", 0)));

        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER);
        add(content, row, 9);
        for (int i=0;i<stars.length;i++) {
            final int value=i+1;
            Button star=button("☆", false);
            star.setTextSize(25);
            star.setPadding(0,0,0,0);
            star.setContentDescription(value+" bintang");
            star.setOnClickListener(v -> {selected=value; update();});
            stars[i]=star;
            row.addView(star,new LinearLayout.LayoutParams(0,dp(48),1));
        }
        review=new EditText(activity);
        review.setHint("Catatan untuk driver (opsional)");
        review.setTextColor(ink);
        review.setHintTextColor(secondary);
        review.setTextSize(14);
        review.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        review.setMinLines(2);
        review.setMaxLines(4);
        review.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(500)});
        review.setPadding(dp(12),dp(8),dp(12),dp(8));
        review.setBackground(shape(dark?0xff233a55:0xffedf5ff,12));
        add(content,review,8);
        rating=button("Kirim rating",true);
        rating.setOnClickListener(v -> sendRating());
        add(content,rating,6);
        tip=button("Berikan tip",false);
        tip.setOnClickListener(v -> {
            if(!tipStatusKnown) refresh();
            else chooseTip();
        });
        add(content,tip,6);
        note=text("",12,secondary,false);
        note.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(content,note,7);
        close=button(onDone==null?"Selesai":"Ke beranda",false);
        close.setOnClickListener(v -> {
            if (onDone!=null) onDone.run();
            else dialog.dismiss();
        });
        add(content,close,5);
        update();
        if (container!=null) {
            container.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
            scroll.setFocusableInTouchMode(true);
            scroll.requestFocus();
        } else {
            dialog.setContentView(scroll);
            dialog.show();
            Window window=dialog.getWindow();
            if(window!=null) {
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                int width=activity.getResources().getConfiguration().screenWidthDp;
                window.setLayout(dp(Math.min(408,Math.max(220,width-28))),-2);
                window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            }
        }
        refresh();
    }

    boolean isShowing(){return dialog==null?!activity.isFinishing()&&!activity.isDestroyed():dialog.isShowing();}
    boolean isBusy(){return busy;}
    void dismiss(){if(dialog!=null)dialog.dismiss();else network.destroy();}

    private void refresh() {
        request(false,"Memeriksa saldo TransPay…", () -> TransivaHttpRepository.postJson(
                activity,ApiConfig.server("customer_tip_driver.php"),payload("status"),12000), response -> {
            tipStatusKnown=true;
            balance=response.optLong("customer_balance",0);
            canTip=response.optBoolean("can_tip",false);
            sent=response.optInt("tip_amount",0);
            saved=response.optInt("customer_rating",saved);
            food=response.optBoolean("food",food);
            JSONObject driver=response.optJSONObject("driver");
            if(driver!=null)bindProfile(driver.optString("name"),driver.optString("photo"),driver.optDouble("rating",0));
            note.setText(sent>0?"Tip "+money(sent)+" sudah diterima driver."
                    :canTip?"Saldo TransPay "+money(balance):balance<TIPS[0]
                    ?"Saldo TransPay minimal "+money(TIPS[0])+" untuk memberi tip."
                    :"Tip belum tersedia untuk pesanan ini.");
        });
    }

    private void sendRating() {
        final int value=selected;
        if(value<1||saved>0||busy)return;
        final String comment=review.getText().toString().trim();
        request(false,"Menyimpan rating…",() -> {
            JSONObject data=payload("").put("rating",value).put("review",comment);
            if(food)data.put("driver",new JSONObject().put("rating",value).put("comment",comment));
            return TransivaHttpRepository.postJson(activity,ApiConfig.server(
                    food?"customer_food_order_review.php":"save_driver_review.php"),data,12000);
        },response -> {
            saved=response.optInt("rating",value);
            if(response.has("driver_rating"))bindProfile("","",response.optDouble("driver_rating"));
            note.setText("Rating Anda tersimpan.");
        });
    }

    private void chooseTip() {
        if(!canTip||busy||sent>0)return;
        List<Integer> available=new ArrayList<>();
        List<String> labels=new ArrayList<>();
        for(int amount:TIPS)if(amount<=balance){available.add(amount);labels.add(money(amount));}
        if(available.isEmpty())return;
        new TransivaAlertDialogBuilder(activity).setTitle("Pilih nominal tip")
                .setItems(labels.toArray(new String[0]),(d,index) -> confirmTip(available.get(index)))
                .setNegativeButton("Batal",null).show();
    }

    private void confirmTip(int amount) {
        new TransivaAlertDialogBuilder(activity).setTitle("Kirim tip "+money(amount)+"?")
                .setMessage("Saldo TransPay akan berkurang dan tip masuk penuh ke saldo driver.")
                .setNegativeButton("Batal",null)
                .setPositiveButton("Kirim tip",(d,w) -> {
                    if(!isShowing()||busy||sent>0)return;
                    request(true,"Mengirim tip…",() -> TransivaHttpRepository.postJson(activity,
                            ApiConfig.server("customer_tip_driver.php"),payload("send").put("amount",amount),15000),response -> {
                        sent=response.optInt("tip_amount",amount);
                        balance=response.optLong("customer_balance",balance);
                        canTip=false;
                        note.setText("Tip "+money(sent)+" sudah diterima driver.");
                    });
                }).show();
    }

    private JSONObject payload(String action)throws org.json.JSONException {
        return new JSONObject().put("order_id",orderId).put("source",source).put("action",action);
    }

    private interface Call {JSONObject run()throws Exception;}
    private interface Result {void accept(JSONObject data);}

    private void request(boolean sendingTip, String status, Call call, Result result) {
        busy=true;
        note.setText(status);
        update();
        network.execute(() -> {
            try {
                JSONObject response=call.run();
                if(!response.optBoolean("success"))throw new IllegalStateException(response.optString("message"));
                network.post(main,() -> {busy=false;result.accept(response);update();});
            } catch(Exception error) {
                network.post(main,() -> {
                    busy=false;
                    if(sendingTip)tipStatusKnown=false;
                    String message=error instanceof TransivaHttpRepository.ServerResponseException
                            ||error instanceof IllegalStateException?error.getMessage():"Koneksi terputus. Silakan coba lagi.";
                    note.setText(CallPeerIdentity.first(message,"Permintaan belum terkonfirmasi."));
                    update();
                });
            }
        },() -> network.post(main,() -> {
            busy=false;
            note.setText("Aplikasi sedang sibuk. Silakan coba lagi.");
            update();
        }));
    }

    private void update() {
        int count=saved>0?saved:selected;
        for(int i=0;i<stars.length;i++) {
            stars[i].setText(i<count?"★":"☆");
            stars[i].setTextColor(i<count?(dark?0xffffce72:GOLD):secondary);
            stars[i].setSelected(i<count);
            stars[i].setEnabled(!busy&&saved==0);
        }
        review.setVisibility(saved>0?View.GONE:View.VISIBLE);
        review.setEnabled(!busy);
        rating.setText(saved>0?"Rating tersimpan":"Kirim rating");
        rating.setEnabled(!busy&&selected>0&&saved==0);
        tip.setText(sent>0?"Tip terkirim":!tipStatusKnown&&!busy?"Periksa saldo TransPay":"Berikan tip");
        tip.setEnabled(!busy&&sent==0&&(!tipStatusKnown||canTip));
        close.setEnabled(!busy);
        if(dialog!=null)dialog.setCancelable(!busy);
    }

    private void bindProfile(String driverName,String portrait,double average) {
        if(!driverName.isEmpty())name.setText(driverName);
        if(photo.getDrawable()==null||!portrait.isEmpty())RemoteImageLoader.loadCenterCrop(photo,
                CustomerDriverIdentity.mediaUrl(portrait),R.drawable.ic_nav_profile);
        reputation.setText(average>0?"★ "+String.format(new Locale("id","ID"),"%.1f",average)
                :"Belum ada rating");
    }

    private void add(LinearLayout parent,View child,int top) {
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.topMargin=dp(top);
        parent.addView(child,params);
    }

    private TextView text(String value,int size,int color,boolean bold) {
        TextView view=new TextView(activity);
        view.setText(value);view.setTextSize(size);view.setTextColor(color);view.setGravity(Gravity.CENTER);
        if(bold)view.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        return view;
    }

    private Button button(String title,boolean primary) {
        Button button=new Button(activity);
        button.setText(title);button.setAllCaps(false);button.setTextSize(14);button.setMinHeight(dp(46));
        button.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},
                new int[]{dark?0xff9eb0c6:0xff667a92,primary?Color.WHITE:dark?0xffacd2ff:BLUE}));
        int base=primary?BLUE:dark?0xff233a55:0xffedf5ff;
        button.setBackgroundTintList(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},
                new int[]{dark?0xff27384d:0xffeaf0f7,base}));
        button.setBackground(shape(base,13));
        return button;
    }

    private GradientDrawable shape(int color,int radius) {
        GradientDrawable background=new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(radius));
        return background;
    }

    private int dp(int value){return Math.round(value*activity.getResources().getDisplayMetrics().density);}
    private static String money(long value){return "Rp"+NumberFormat.getIntegerInstance(new Locale("id","ID")).format(value);}
}
