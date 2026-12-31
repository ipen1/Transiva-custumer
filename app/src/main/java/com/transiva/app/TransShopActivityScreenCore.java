package com.transiva.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebSettings;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONObject;
import org.json.JSONArray;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
class TransShopActivityScreenCore extends CustomerAdaptiveActivity {



    protected static final String BASE_URL = "https://transiva.my.id/";
    private android.widget.ScrollView shoppingScroll;
    private boolean shoppingPlanExpanded;
    private boolean primaryNoteSaved;
    private DeliveryMapChrome deliveryChrome;
    private LinearLayout titipTop, titipPoints, titipSearchHost;
    private View titipLinkRow, titipEstimate;
    private TextView premiumFareStatus;
    private Button titipConfirm;
    private TransSendInlinePointSearch titipSearch;
    private final CustomerLifecycleNetworkScope titipSearchNetwork=new CustomerLifecycleNetworkScope();
    private int royaltyOriginalFare;
    private void setShoppingPlanExpanded(boolean expanded){
        shoppingPlanExpanded=expanded;
        if(shoppingScroll!=null){
            boolean opening=expanded&&shoppingScroll.getVisibility()!=View.VISIBLE;
            shoppingScroll.setVisibility(expanded?View.VISIBLE:View.GONE);
            if(opening&&!isCatalogOrder())DeliveryMapChrome.animateIn(shoppingScroll);
        }
        updateShoppingDetailsLabel();
        if(!expanded)hideShoppingKeyboard();
    }
    private void updateShoppingDetailsLabel() {
        if (noteChoiceBtn == null) return;
        String label = isCatalogOrder() ? "Detail belanja" : "List belanja";
        noteChoiceBtn.setText(label + (shoppingPlanExpanded ? " ▴" : " ▾"));
    }
    private void hideShoppingKeyboard(){try{View focus=getCurrentFocus();if(focus!=null){((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(focus.getWindowToken(),0);focus.clearFocus();}}catch(Exception ignored){}}
    private void compactShopButton(Button b){b.setMinHeight(0);b.setMinimumHeight(0);b.setMinWidth(0);b.setMinimumWidth(0);b.setSingleLine(true);b.setEllipsize(android.text.TextUtils.TruncateAt.END);b.setIncludeFontPadding(false);b.setPadding(dp(7),0,dp(7),0);if(android.os.Build.VERSION.SDK_INT>=21){b.setElevation(0);b.setStateListAnimator(null);}}

    private JSONObject shoppingStopRule;
    private TextView shoppingTariffText;
    private EditText shoppingBudgetInput;
    private String restoredShoppingBudget = "";
    private JSONArray shoppingStops=new JSONArray();
    private final java.util.ArrayList<EditText> shoppingStopInputs=new java.util.ArrayList<>();
    private LinearLayout shoppingPlanBox;
    private boolean selectingShoppingStop;
    private int allowedShoppingStops=2;
    private void readStopDrafts(){for(int i=0;i<shoppingStops.length()&&i<shoppingStopInputs.size();i++){try{shoppingStops.getJSONObject(i).put("note",shoppingStopInputs.get(i).getText().toString().trim());}catch(Exception ignored){}}}
    private JSONArray shopWaypoints(){readStopDrafts();JSONArray result=new JSONArray();for(int i=0;i<shoppingStops.length();i++){JSONObject w=shoppingStops.optJSONObject(i);if(w==null)continue;try{JSONObject copy=new JSONObject(w.toString());copy.put("sequence",i+1);String note=copy.optString("note");copy.put("note",note.length()>180?note.substring(0,180):note);result.put(copy);}catch(Exception ignored){}}return result;}
    private JSONObject shopPlanPayload(){readStopDrafts();JSONObject p=new JSONObject();JSONArray notes=new JSONArray();for(int i=0;i<shoppingStops.length();i++)notes.put(shoppingStops.optJSONObject(i).optString("note"));try{p.put("pickup_note",noteInput.getText().toString().trim());p.put("stop_notes",notes);}catch(Exception ignored){}return p;}
    private String shopRouteKey(){StringBuilder s=new StringBuilder();for(int i=0;i<shoppingStops.length();i++){JSONObject w=shoppingStops.optJSONObject(i);s.append('|').append(w.optDouble("latitude")).append(',').append(w.optDouble("longitude"));}return s.toString();}
    private EditText shopListInput(String value,String hint,int max){EditText input=new EditText(this);input.setText(value);input.setHint(hint);input.setTextSize(isCatalogOrder()?13:12);input.setSingleLine(false);input.setMinLines(1);input.setMaxLines(4);input.setGravity(Gravity.TOP);input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(max)});input.setPadding(dp(isCatalogOrder()?10:8),dp(isCatalogOrder()?8:6),dp(isCatalogOrder()?10:8),dp(isCatalogOrder()?8:6));input.setBackground(roundStroke("#F8FBFF","#D7E6F8",dp(12),1));return input;}
    private void buildShoppingPlan(LinearLayout parent){
        shoppingScroll=isCatalogOrder()?new android.widget.ScrollView(this):new DeliveryMapChrome.CappedScroll(this,dp(230));shoppingScroll.setFillViewport(false);shoppingScroll.setVerticalScrollBarEnabled(false);
        shoppingPlanBox=new LinearLayout(this);shoppingPlanBox.setOrientation(LinearLayout.VERTICAL);shoppingPlanBox.setPadding(dp(10),dp(8),dp(10),dp(8));shoppingPlanBox.setBackground(roundStroke("#FFFFFF","#D7E6F8",dp(16),1));
        shoppingScroll.addView(shoppingPlanBox,new android.widget.ScrollView.LayoutParams(-1,-2));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(200));lp.setMargins(0,dp(4),0,0);parent.addView(shoppingScroll,lp);shoppingScroll.setVisibility(View.GONE);renderShoppingPlan();
    }
    private void renderShoppingPlan(){
        if(shoppingPlanBox==null)return;
        if (shoppingBudgetInput != null) restoredShoppingBudget = shoppingBudgetInput.getText().toString();
        readStopDrafts();shoppingPlanBox.removeAllViews();shoppingStopInputs.clear();
        LinearLayout editorHead=new LinearLayout(this);editorHead.setGravity(Gravity.CENTER_VERTICAL);editorHead.addView(text("List Belanjaan · "+(shoppingStops.length()+1)+" toko",12,"#0B3A78",true),new LinearLayout.LayoutParams(0,dp(isCatalogOrder()?40:32),1));
        Button collapse=smallButton("Tutup ▴","#FFFFFF","#0B7CFF","#FFFFFF");compactShopButton(collapse);collapse.setTextSize(11);editorHead.addView(collapse,new LinearLayout.LayoutParams(dp(isCatalogOrder()?76:68),dp(isCatalogOrder()?40:32)));collapse.setOnClickListener(v->setShoppingPlanExpanded(false));shoppingPlanBox.addView(editorHead);
        shoppingPlanBox.addView(text("Toko pertama",12,"#0B3A78",true));
        TextView origin=text(pickupAddress,11,"#64748B",false);origin.setSingleLine(true);origin.setEllipsize(android.text.TextUtils.TruncateAt.END);shoppingPlanBox.addView(origin);
        if (!isCatalogOrder()) {
            if (noteInput.getParent() instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup) noteInput.getParent()).removeView(noteInput);
            }
            shoppingPlanBox.addView(new ShopSavedNoteView(this, noteInput, primaryNoteSaved,
                    saved -> primaryNoteSaved = saved), new LinearLayout.LayoutParams(-1, -2));
        }
        for (int i = 0; i < shoppingStops.length(); i++) {
            final int position = i;
            JSONObject stop = shoppingStops.optJSONObject(i);
            LinearLayout section = new LinearLayout(this);
            section.setOrientation(LinearLayout.VERTICAL);
            section.setTag(stop);
            LinearLayout.LayoutParams sectionParams = new LinearLayout.LayoutParams(-1, -2);
            sectionParams.topMargin = dp(8);
            shoppingPlanBox.addView(section, sectionParams);

            LinearLayout header = new LinearLayout(this);
            header.setGravity(Gravity.CENTER_VERTICAL);
            section.addView(header, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout labels = new LinearLayout(this);
            labels.setOrientation(LinearLayout.VERTICAL);
            header.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
            labels.addView(text("Singgah " + (i + 1), 12, "#B45309", true));
            TextView address = text(stop.optString("address"), 11, "#64748B", false);
            address.setSingleLine(true);
            address.setEllipsize(android.text.TextUtils.TruncateAt.END);
            address.setTag("stop_address");
            labels.addView(address);

            Button remove = smallButton("Hapus", "#FFFFFF", "#B45309", "#FFFFFF");
            remove.setTextSize(11);
            compactShopButton(remove);
            remove.setBackgroundColor(Color.TRANSPARENT);
            remove.setContentDescription("Hapus Singgah " + (i + 1));
            header.addView(remove, new LinearLayout.LayoutParams(dp(60), dp(44)));
            remove.setOnClickListener(v -> removeShoppingStop(position));

            EditText input = shopListInput(stop.optString("note"),
                    "Beli apa di titik ini? Contoh: telur 1 kg, minyak 1 liter", 1500);
            shoppingStopInputs.add(input);
            section.addView(new ShopSavedNoteView(this, input, stop.optBoolean("note_saved", false),
                    saved -> {
                        try { stop.put("note_saved", saved); }
                        catch (org.json.JSONException ignored) {}
                    }), new LinearLayout.LayoutParams(-1, -2));
        }
        shoppingBudgetInput = shopListInput(restoredShoppingBudget, "Plafon barang (Rp, opsional)", 9);
        shoppingBudgetInput.setSingleLine(true);
        shoppingBudgetInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        shoppingBudgetInput.setContentDescription("Plafon barang di luar ongkir");
        shoppingPlanBox.addView(shoppingBudgetInput, new LinearLayout.LayoutParams(-1,-2));
        updateShoppingStopButton();
        shoppingTariffText=text(shopTariffLabel(),10,"#64748B",false);shoppingPlanBox.addView(shoppingTariffText);
        if(cartDetailText!=null&&cartDetailText.getVisibility()==View.VISIBLE){if(cartDetailText.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)cartDetailText.getParent()).removeView(cartDetailText);shoppingPlanBox.addView(cartDetailText,new LinearLayout.LayoutParams(-1,-2));}
        updateShoppingDetailsLabel();
    }
    private void removeShoppingStop(int position) {
        if (ordering) return;
        readStopDrafts();
        JSONArray remaining = new JSONArray();
        for (int i = 0; i < shoppingStops.length(); i++) {
            if (i != position) remaining.put(shoppingStops.optJSONObject(i));
        }
        shoppingStops = remaining;
        selectingShoppingStop = false;
        shoppingStopInputs.clear();
        renderShoppingPlan();
        mapView.setWaypoints(shopWaypoints());
        mapView.clearRoute();
        updateModeUI();
        invalidateShopQuote();
        requestPaymentQuote();
    }

    private Button addStopButton;
    private boolean deliveryOverride;
    private boolean editingDelivery;
    private boolean cameraTouched;
    private boolean gpsPending;

    private void updateShoppingStopButton() {
        if (addStopButton == null) return;
        boolean available = !isCatalogOrder() && shoppingStops.length() < allowedShoppingStops;
        if (!available && selectingShoppingStop) {
            selectingShoppingStop = false;
            closeTitipSearch();
            updateModeUI();
        }
        addStopButton.setVisibility(!isCatalogOrder()&&(available||shoppingStops.length()>0) ? View.VISIBLE : View.GONE);
        SmartRidePremiumUi.stopCount(addStopButton,selectingShoppingStop ? "Batal" : shoppingStops.length()==0?"+ Singgah":
                "Singgah "+shoppingStops.length()+"/"+allowedShoppingStops);
        addStopButton.setContentDescription(selectingShoppingStop?"Batal pilih persinggahan":
                "Tambah persinggahan "+shoppingStops.length()+" dari "+allowedShoppingStops);
    }

    private void toggleShoppingStopSelection() {
        if (ordering || !mapReady || isCatalogOrder()) return;
        if(shoppingStops.length()>=allowedShoppingStops){setShoppingPlanExpanded(true);return;}
        closeTitipSearch();
        selectingShoppingStop = !selectingShoppingStop;
        cameraTouched = true;
        setShoppingPlanExpanded(false);
        updateModeUI();
        if(selectingShoppingStop&&!isCatalogOrder())openTitipSearch("stop");
    }

    private String shopTariffLabel(){if(shoppingStopRule==null)return "Ongkir dan singgah mengikuti tarif admin. Harga barang dikonfirmasi dengan driver lewat chat.";return "Singgah Rp"+formatMoney(shoppingStopRule.optInt("stop_fee"))+"/titik · tunggu gratis "+CustomerStopPricing.freeTime(shoppingStopRule)+", lalu Rp"+formatMoney(shoppingStopRule.optInt("rate_per_minute"))+"/menit dimulai. Harga barang di luar ongkir.";}
    private void addShoppingStop(){
        if (ordering || !mapReady || isCatalogOrder() || shoppingStops.length() >= allowedShoppingStops) return;
        closeTitipSearch();
        com.google.android.gms.maps.model.LatLng point = mapView.getCenter();
        final double lat = point.latitude, lng = point.longitude;
        if (!validCoord(lat, lng)) return;
        selectingShoppingStop = false;
        mapView.clearRoute();
        final JSONObject added = new JSONObject();
        try {
            added.put("latitude", lat).put("longitude", lng)
                    .put("address", shortCoord(lat, lng)).put("note", "");
        } catch (org.json.JSONException invalidPoint) {
            updateModeUI();
            return;
        }
        shoppingStops.put(added);
        renderShoppingPlan();
        setShoppingPlanExpanded(true);
        shoppingScroll.post(() -> {
            View section = shoppingPlanBox.findViewWithTag(added);
            if (section != null && shoppingPlanExpanded) shoppingScroll.smoothScrollTo(0, section.getTop());
        });
        mapView.setWaypoints(shopWaypoints());
        updateModeUI();
        invalidateShopQuote();
        requestPaymentQuote();

        featureRuntime.execute(() -> {
            String address = buildSmartAddress(lat, lng);
            featureRuntime.post(mainHandler, () -> {
                if (destroyed) return;
                try { added.put("address", address); }
                catch (org.json.JSONException ignored) {}
                View section = shoppingPlanBox.findViewWithTag(added);
                if (section != null) {
                    TextView label = (TextView) section.findViewWithTag("stop_address");
                    if (label != null) label.setText(address);
                }
            });
        }, () -> {});
    }
    @Override protected void onSaveInstanceState(Bundle out){readStopDrafts();out.putBoolean("shop_delivery_override",deliveryOverride);out.putDouble("shop_delivery_lat",deliveryLat);out.putDouble("shop_delivery_lng",deliveryLng);out.putString("shop_delivery_address",deliveryAddress);out.putDouble("shop_pickup_lat",pickupLat);out.putDouble("shop_pickup_lng",pickupLng);out.putString("shop_pickup_address",pickupAddress);out.putString("shop_stops",shoppingStops.toString());if(displayedCatalogItems!=null)out.putString("shop_catalog_items",displayedCatalogItems.toString());out.putString("shop_primary_note",noteInput==null?"":noteInput.getText().toString());out.putBoolean("shop_primary_saved",primaryNoteSaved);out.putString("shop_goods_budget",shoppingBudgetInput==null?restoredShoppingBudget:shoppingBudgetInput.getText().toString());out.putString("shop_voucher",voucherInput==null?"":voucherInput.getText().toString());super.onSaveInstanceState(out);}
    protected static final String CREATE_ORDER_URL = BASE_URL + "server/createOrder.php";
    protected static final String PROFILE_URL = BASE_URL + "server/get_customer_profile.php";
    protected static final String PAYMENT_QUOTE_URL = BASE_URL + "server/ride_payment_quote.php";
    protected static final String RESOLVE_MAPS_URL = BASE_URL + "server/resolve_google_maps.php";
    protected static final String GET_BUSINESSES_URL = BASE_URL + "server/getBusinesses.php";
    protected static final String GET_LAUNDRIES_URL = BASE_URL + "server/admin_get_laundries.php";
    protected static final String GET_ONLINE_DRIVERS_URL = BASE_URL + "server/get_map_drivers.php";
    protected static final int REQ_LOCATION = 44;
    protected static final int TIMEOUT_MS = 25000;

    protected final Handler mainHandler = new Handler(Looper.getMainLooper());
    protected final CustomerFeatureRuntimeController featureRuntime = new CustomerFeatureRuntimeController(CustomerRealtimeCoordinator.Role.SHOP);

    protected TransivaGoogleMapView mapView;
    protected TextView pickupText, deliveryText, modeText, fareText, paymentSummaryText, driverAvailabilityText;
    protected TextView distanceInfoText, durationInfoText, originalPriceText, finalPriceText, discountInfoText;
    protected Button voucherChoiceBtn, noteChoiceBtn, paymentChoiceBtn;
    protected EditText googleMapInput, noteInput, voucherInput;
    protected TextView cartDetailText;
    protected Button pickupBtn, deliveryBtn, gpsBtn, orderBtn, backBtn, useLinkBtn;
    protected ProgressBar progressBar;

    protected boolean mapReady = false;
    protected boolean ordering = false;
    protected String mode = "pickup";

    protected String username = "";
    protected String authToken = "";
    protected String paymentMethod = "cash";
    protected int userId = 0;

    protected double pickupLat = 0, pickupLng = 0;
    protected double deliveryLat = 0, deliveryLng = 0;

    protected String catalogStoreName = "";
    protected boolean catalogPickup = false;

    private boolean isCatalogOrder() {
        return getIntent().hasExtra("transshop_store_json");
    }

    private String shoppingName() {
        return isCatalogOrder() ? "TransShop" : "TransTitip";
    }
    protected String pickupAddress = "Lokasi Belanja";
    protected String deliveryAddress = "Lokasi Pengantaran";
    protected boolean destroyed = false;
    private final CustomerFareQuoteGate shopFareGate = new CustomerFareQuoteGate();
    private SmartRoutingQuote quotedRoute;
    private final SmartRoutingQuote.Choice routeChoice=new SmartRoutingQuote.Choice();
    private String routeChoiceKey(){return SmartRoutingQuote.key(pickupLat,pickupLng,deliveryLat,deliveryLng,shopWaypoints());}
    private void chooseRoad(){
        SmartRoutingQuote road=quotedRoute;
        if(road==null||ordering||!shopFareGate.hasQuote(currentShopQuoteKey()))return;
        String key=routeChoiceKey();road.choose(this,hash->{
            if(road!=quotedRoute||ordering||!key.equals(routeChoiceKey()))return;
            routeChoice.set(key,hash);nextShopFullSearch=hash==null||hash.isEmpty();requestPaymentQuote();
        });
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) restoredShoppingBudget = savedInstanceState.getString("shop_goods_budget", "");
        try {
            CustomerWindowPolicy.status(getWindow(), Color.parseColor("#071426"));
            CustomerWindowPolicy.navigation(getWindow(), Color.parseColor("#071426"));
        } catch (Exception ignored) {}

        readUser();
        buildLayout();
        String catalogList = getIntent().getStringExtra("transshop_catalog_list");
        if (catalogList != null && !catalogList.trim().isEmpty() && noteInput != null) noteInput.setText(catalogList);
        if(savedInstanceState!=null){try{pickupLat=savedInstanceState.getDouble("shop_pickup_lat",0);pickupLng=savedInstanceState.getDouble("shop_pickup_lng",0);pickupAddress=savedInstanceState.getString("shop_pickup_address",pickupAddress);if(validCoord(pickupLat,pickupLng))setShopPoint(pickupBtn,"Belanja di sini",pickupAddress);shoppingStops=new JSONArray(savedInstanceState.getString("shop_stops","[]"));noteInput.setText(savedInstanceState.getString("shop_primary_note",noteInput.getText().toString()));}catch(Exception ignored){}}
        if(savedInstanceState!=null)primaryNoteSaved=savedInstanceState.getBoolean("shop_primary_saved",false);
        String claimedVoucher=savedInstanceState==null?getIntent().getStringExtra("royalty_voucher_code"):savedInstanceState.getString("shop_voucher","");
        if(claimedVoucher!=null&&voucherInput!=null){voucherInput.setText(claimedVoucher);shopVoucherLabel(claimedVoucher.trim().isEmpty()?"Voucher":"Voucher dipilih");}
        renderShoppingPlan();
        featureRuntime.execute(()->{try{JSONObject r=postJson(BASE_URL+"server/ride_stop_config.php",new JSONObject().put("service_type","Transbike"));JSONObject rule=r.optJSONObject("stop_pricing");if(r.optBoolean("success")&&rule!=null)featureRuntime.post(mainHandler,()->{shoppingStopRule=rule;allowedShoppingStops=CustomerStopPricing.maxStops(rule);renderShoppingPlan();});}catch(Exception ignored){}},()->{});
        if (savedInstanceState != null && savedInstanceState.getBoolean("shop_delivery_override")) {
            deliveryOverride = true;
            deliveryLat = savedInstanceState.getDouble("shop_delivery_lat");
            deliveryLng = savedInstanceState.getDouble("shop_delivery_lng");
            deliveryAddress = savedInstanceState.getString("shop_delivery_address", deliveryAddress);
            showDeliveryPoint();
        } else {
            loadDeliveryLocation();
        }
        applyCatalogCheckout();
        if (savedInstanceState != null && catalogCheckout != null && savedInstanceState.containsKey("shop_catalog_items")) {
            try {
                renderCatalogCart(catalogCheckout.getString("store_id"), new JSONArray(savedInstanceState.getString("shop_catalog_items")));
            } catch (org.json.JSONException invalid) {
                toastDialog("Rincian keranjang tersimpan belum dapat dibaca.");
            }
        }
        renderShoppingPlan();
        finishPointSelection();
        requestPaymentQuote();
    }

    private JSONObject catalogCheckout;
    private JSONArray displayedCatalogItems;

    protected void applyCatalogCheckout() {
        String raw = getIntent().getStringExtra("transshop_store_json");
        if (raw == null || raw.isEmpty()) return;
        try {
            org.json.JSONObject shop = new org.json.JSONObject(raw);
            catalogStoreName = shop.optString("name", "Toko").trim();
            double lat = shop.optDouble("latitude", Double.NaN), lng = shop.optDouble("longitude", Double.NaN);
            if (Double.isNaN(lat) || Double.isNaN(lng) || !validCoord(lat,lng)) {
                toastDialog("Toko belum menyimpan GPS. Pilih titik toko pada peta sebelum memesan.");
            } else {
                invalidateShopQuote();
                catalogPickup = true; pickupLat=lat; pickupLng=lng;
                pickupAddress = catalogStoreName + " - " + shop.optString("location", "");
                pickupBtn.setText("Belanja di " + catalogStoreName + "\n" + shortAddress(shop.optString("location", "")));
                pickupText.setText("Belanja di: " + pickupAddress);
                if (mapView != null) {mapView.setPickup(lat,lng,pickupAddress);if(mapReady)mapView.moveTo(lat,lng,17f);}
                updateModeUI();
            }
            JSONArray cart = new JSONArray(getIntent().getStringExtra("transshop_cart_json"));
            renderCatalogCart(shop.getString("id"), cart);
        } catch (Exception invalid) {
            toastDialog("Detail katalog tidak dapat dibaca.");
        }
    }

    private void renderCatalogCart(String storeId, JSONArray cart) throws org.json.JSONException {
            org.json.JSONArray products = new org.json.JSONArray();
            for (int i = 0; i < cart.length(); i++) {
                JSONObject line = cart.getJSONObject(i);
                products.put(new JSONObject().put("id", line.getString("id"))
                        .put("quantity", line.getInt("quantity")).put("price", Math.round(line.getDouble("price"))));
            }
            catalogCheckout = new JSONObject().put("store_id", storeId).put("items", products);
            displayedCatalogItems = cart;
            StringBuilder detail = new StringBuilder("Dibelikan oleh driver · " + catalogStoreName);
            double subtotal=0;
            for(int i=0;i<cart.length();i++) {org.json.JSONObject line=cart.optJSONObject(i);if(line==null)continue;
                int qty=line.optInt("quantity");double price=line.optDouble("price");subtotal+=qty*price;
                detail.append("\n").append(qty).append("x ").append(line.optString("name")).append(" • Rp ").append(String.format(java.util.Locale.forLanguageTag("id-ID"),"%,.0f",qty*price));
            }
            detail.append("\nSubtotal produk: Rp ").append(String.format(java.util.Locale.forLanguageTag("id-ID"),"%,.0f",subtotal)).append(" · harga barang mengikuti struk toko");
            if(cartDetailText!=null){cartDetailText.setText(detail.toString());cartDetailText.setVisibility(View.VISIBLE);}
            updateShoppingDetailsLabel();
    }

    private boolean showCatalogReview(JSONObject response) {
        if (response == null || catalogCheckout == null || !"SHOP_CATALOG_CHANGED".equals(response.optString("code"))) return false;
        JSONObject review = response.optJSONObject("catalog_review");
        if (review == null) return false;
        JSONArray changes = review.optJSONArray("changes");
        JSONArray revised = review.optJSONArray("items");
        if (changes == null || revised == null) return false;
        StringBuilder detail = new StringBuilder();
        for (int i = 0; i < changes.length(); i++) {
            JSONObject change = changes.optJSONObject(i);
            if (change == null) continue;
            String key = change.optString("id");
            String name = change.optString("name", catalogName(key));
            if (detail.length() > 0) detail.append("\n");
            detail.append(name);
            if ("unavailable".equals(change.optString("reason"))) {
                detail.append(" · tidak tersedia");
            } else {
                detail.append(" · ").append(change.optInt("quantity")).append("× Rp").append(formatMoney(change.optInt("price")));
            }
        }
        detail.append("\n\nSubtotal terbaru Rp").append(java.text.NumberFormat.getIntegerInstance(new Locale("id", "ID")).format(review.optLong("subtotal")));
        android.app.AlertDialog.Builder dialog = new android.app.AlertDialog.Builder(this)
                .setTitle("Periksa perubahan keranjang").setMessage(detail.toString())
                .setNegativeButton("Kembali", null);
        if (revised.length() > 0) {
            dialog.setPositiveButton("Pakai rincian terbaru", (window, button) -> {
                try {
                    renderCatalogCart(catalogCheckout.getString("store_id"), revised);
                    invalidateShopQuote();
                    requestPaymentQuote();
                } catch (org.json.JSONException invalid) {
                    toastDialog("Rincian belum bisa diperbarui. Buka kembali toko.");
                }
            });
        }
        dialog.show();
        return true;
    }

    private String catalogName(String id) {
        if (displayedCatalogItems != null) {
            for (int i = 0; i < displayedCatalogItems.length(); i++) {
                JSONObject item = displayedCatalogItems.optJSONObject(i);
                if (item != null && id.equals(item.optString("id"))) return item.optString("name", id);
            }
        }
        return id;
    }

    protected void readUser() {
        SharedPreferences sp = getSharedPreferences("transiva", MODE_PRIVATE);

        try {
            SessionManager session = new SessionManager(this);
            // Token dibaca terpisah dari status session agar session lama yang masih valid
            // tetap dapat dimigrasikan oleh SessionManager.getToken().
            authToken = session.getToken();
            if (session.isLoggedIn()) {
                username = firstNonEmpty(
                        session.getUsername(),
                        session.getName(),
                        sp.getString("username", ""),
                        sp.getString("user_username", ""),
                        sp.getString("player_username", "")
                );

                try {
                    userId = Integer.parseInt(firstNonEmpty(
                            session.getId(),
                            session.getUserId(),
                            String.valueOf(sp.getInt("user_id", 0)),
                            String.valueOf(sp.getInt("id", 0)),
                            "0"
                    ));
                } catch (Exception ignored) {
                    userId = 0;
                }

                return;
            }
        } catch (Exception ignored) {}

        username = firstNonEmpty(
                sp.getString("username", ""),
                sp.getString("user_username", ""),
                sp.getString("player_username", "")
        );

        userId = sp.getInt(
                "user_id",
                sp.getInt("id", 0)
        );

        if (userId <= 0) {
            try {
                userId = Integer.parseInt(firstNonEmpty(
                        sp.getString("user_id", ""),
                        sp.getString("id", ""),
                        "0"
                ));
            } catch (Exception ignored) {
                userId = 0;
            }
        }
    }

    protected void buildLayout() {
        boolean premium=!isCatalogOrder();
        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(Color.parseColor("#071426"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(7), dp(7), dp(7), dp(7));
        page.addView(root,new FrameLayout.LayoutParams(-1,-1));

        /* =========================
         * HEADER COMPACT
         * ========================= */
        LinearLayout topCard = new LinearLayout(this);
        topCard.setOrientation(LinearLayout.VERTICAL);
        topCard.setPadding(dp(9), dp(6), dp(9), dp(6));
        topCard.setBackground(roundStroke("#F8FBFF", "#D7E6F8", dp(14), 1));
        root.addView(topCard, new LinearLayout.LayoutParams(-1, -2));
        if(premium){
            titipTop=topCard;topCard.setPadding(0,0,0,0);
            topCard.setBackgroundColor(Color.TRANSPARENT);
        }

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        topCard.addView(titleRow, new LinearLayout.LayoutParams(-1, premium?-2:dp(40)));

        LinearLayout wordmark=new LinearLayout(this);wordmark.setOrientation(LinearLayout.VERTICAL);wordmark.setGravity(Gravity.CENTER_VERTICAL);
        String category = TransShopCategoriesActivity.label(
                getIntent().getStringExtra(TransShopCategoriesActivity.CATEGORY));
        TextView title = text(category.isEmpty() ? shoppingName() : category, 17, "#0B3A78", true);wordmark.addView(title);
        TextView signature=text("KARYA DIGITAL INDONESIA",7,"#A17A2B",true);wordmark.addView(signature);
        titleRow.addView(wordmark,new LinearLayout.LayoutParams(0,premium?-2:-1,1));
        if(premium){
            wordmark.removeAllViews();
            wordmark.addView(SmartRidePremiumUi.brand(this,shoppingName()),new LinearLayout.LayoutParams(-1,-2));
            CustomerAppSettings.preserveArtwork(titleRow);
        }

        modeText = text("Pilih toko / lokasi belanja", 10, "#64748B", false);
        modeText.setSingleLine(true);modeText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        modeText.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        titleRow.addView(modeText, new LinearLayout.LayoutParams(0, -1, .8f));
        if(premium)modeText.setTextColor(0xFFE4F0FF);

        Button linkToggle=smallButton("Link","#FFFFFF","#0B7CFF","#D7E6F8");compactShopButton(linkToggle);linkToggle.setTextSize(10);
        LinearLayout.LayoutParams linkToggleLp=new LinearLayout.LayoutParams(dp(44),dp(40));linkToggleLp.setMargins(dp(5),0,0,0);titleRow.addView(linkToggle,linkToggleLp);
        Button close = smallButton("×", "#FEE2E2", "#DC2626", "#FECACA");
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(36), dp(40));
        closeLp.setMargins(dp(5), 0, 0, 0);
        titleRow.addView(close, closeLp);
        backBtn = close;
        compactShopButton(close);close.setTextSize(17);
        close.setOnClickListener(v -> finish());
        if(premium){
            titleRow.removeView(close);titleRow.addView(close,0,new LinearLayout.LayoutParams(dp(40),dp(40)));
            close.setText("‹");close.setTextSize(24);close.setTextColor(Color.WHITE);
            DeliveryMapChrome.glass(this,close);
            titleRow.setPadding(0,0,dp(2),0);
            wordmark.setPadding(dp(8),0,0,0);
            linkToggle.setTextColor(Color.WHITE);linkToggle.setContentDescription("Tempel link lokasi belanja");DeliveryMapChrome.glass(this,linkToggle);
            modeText.setVisibility(View.GONE);
        }

        LinearLayout pointRow = new LinearLayout(this);
        pointRow.setOrientation(LinearLayout.HORIZONTAL);
        float fontScale = getResources().getConfiguration().fontScale;
        int pointHeight = Math.max(44, (int) Math.ceil(30 * fontScale));
        LinearLayout.LayoutParams pointRowLp = new LinearLayout.LayoutParams(-1, dp(pointHeight));
        pointRowLp.setMargins(0, dp(4), 0, 0);
        topCard.addView(pointRow, pointRowLp);

        pickupBtn = compactPointButton("Belanja di sini", "Belum dipilih", "#8B2CC4");
        deliveryBtn = compactPointButton("Pengantaran", "Belum dipilih", "#0B7CFF");

        pointRow.addView(pickupBtn, new LinearLayout.LayoutParams(0, -1, 1f));
        LinearLayout.LayoutParams deliveryParams = new LinearLayout.LayoutParams(0, -1, 1f);
        deliveryParams.leftMargin = dp(5);
        pointRow.addView(deliveryBtn, deliveryParams);
        pickupBtn.setMaxLines(2);
        deliveryBtn.setMaxLines(2);
        pickupBtn.setEllipsize(android.text.TextUtils.TruncateAt.END);
        deliveryBtn.setEllipsize(android.text.TextUtils.TruncateAt.END);

        addStopButton = smallButton("＋ Tambah persinggahan", "#FFF4E5", "#B45309", "#F9D6A2");
        compactShopButton(addStopButton);
        addStopButton.setTextSize(11);
        LinearLayout.LayoutParams stopParams = new LinearLayout.LayoutParams(-1, dp(36));
        stopParams.topMargin = dp(4);
        topCard.addView(addStopButton, stopParams);
        addStopButton.setOnClickListener(v -> toggleShoppingStopSelection());
        if(premium){
            titipPoints=new LinearLayout(this);titipPoints.setOrientation(LinearLayout.HORIZONTAL);
            titipPoints.setGravity(Gravity.CENTER_VERTICAL);
            titipPoints.setPadding(dp(5),dp(3),dp(5),dp(3));
            SmartRidePremiumUi.card(titipPoints);
            topCard.removeView(pointRow);topCard.removeView(addStopButton);
            LinearLayout.LayoutParams floatingPoints=new LinearLayout.LayoutParams(-1,-2);floatingPoints.topMargin=dp(4);
            topCard.addView(titipPoints,floatingPoints);
            pointRow.setOrientation(LinearLayout.VERTICAL);
            titipPoints.addView(pointRow,new LinearLayout.LayoutParams(0,-2,1));
            pickupBtn.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
            deliveryBtn.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
            premiumPoint(pickupBtn,"#00FFFFFF","#00FFFFFF",R.drawable.map_shop_pickup_pin);
            premiumPoint(deliveryBtn,"#00FFFFFF","#00FFFFFF",R.drawable.map_shop_delivery_pin);
            SmartRidePremiumUi.endpointIcon(pickupBtn,true);SmartRidePremiumUi.endpointIcon(deliveryBtn,false);
            setShopPoint(pickupBtn,"Belanja","Belum dipilih");
            setShopPoint(deliveryBtn,"Antar","Belum dipilih");
            DeliveryMapChrome.compact(addStopButton,dp(40),11);
            SmartRidePremiumUi.stop(addStopButton);
            titipPoints.addView(addStopButton,new LinearLayout.LayoutParams(-2,-2));
        }

        pickupText = text("Belanja di: belum dipilih", 9, "#334155", false);
        deliveryText = text("Pengantaran: belum dipilih", 9, "#334155", false);
        pickupText.setVisibility(View.GONE);
        deliveryText.setVisibility(View.GONE);

        LinearLayout linkRow = new LinearLayout(this);linkRow.setVisibility(View.GONE);
        linkToggle.setOnClickListener(v->{if(premium)closeTitipSearch();boolean show=linkRow.getVisibility()!=View.VISIBLE;linkRow.setVisibility(show?View.VISIBLE:View.GONE);if(!show)hideShoppingKeyboard();});
        linkRow.setOrientation(LinearLayout.HORIZONTAL);
        linkRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams linkLp = new LinearLayout.LayoutParams(-1, dp(36));
        linkLp.setMargins(0, dp(5), 0, 0);
        topCard.addView(linkRow, linkLp);
        if(premium){titipLinkRow=linkRow;DeliveryMapChrome.surface(this,linkRow);linkRow.setPadding(dp(5),0,dp(5),0);}

        googleMapInput = new EditText(this);
        googleMapInput.setSingleLine(true);
        googleMapInput.setTextSize(10);
        googleMapInput.setHint("Tempel link Google Maps");
        googleMapInput.setBackground(roundStroke("#FFFFFF", "#D7E6F8", dp(11), 1));
        googleMapInput.setPadding(dp(9), 0, dp(9), 0);
        linkRow.addView(googleMapInput, new LinearLayout.LayoutParams(0, -1, 1));

        useLinkBtn = smallButton("Pakai", "#EAF4FF", "#0B7CFF", "#9DCAFF");
        LinearLayout.LayoutParams useLinkLp = new LinearLayout.LayoutParams(dp(62), -1);
        useLinkLp.setMargins(dp(5), 0, 0, 0);
        compactShopButton(useLinkBtn);useLinkBtn.setTextSize(11);
        linkRow.addView(useLinkBtn, useLinkLp);

        /* =========================
         * MAP - PRIORITAS RUANG UTAMA
         * ========================= */
        FrameLayout mapBox = new FrameLayout(this);
        mapBox.setBackground(roundStroke("#EAF4FF", "#AFCFF2", dp(14), 1));
        LinearLayout.LayoutParams mapLp = new LinearLayout.LayoutParams(-1,0,1f);
        mapLp.setMargins(0, dp(6), 0, dp(6));
        root.addView(mapBox, mapLp);

        mapView = new TransivaGoogleMapView(this, TransivaGoogleMapView.Mode.PICKER);
        mapView.setLocalRoadProfile("motor");
        FrameLayout.LayoutParams webLp = new FrameLayout.LayoutParams(-1, -1);
        if(!premium)webLp.setMargins(dp(1), dp(1), dp(1), dp(1));
        mapBox.addView(mapView, webLp);
        mapView.enableShopPicker(() -> handlePointButtonClick("delivery"));
        if(premium){mapView.enableFloatingRideChrome();mapView.useExternalPickerAction();}
        mapView.setGestureListener(new TransivaGoogleMapView.GestureListener() {
            @Override public void onGestureStart() { cameraTouched = true; if(quantumWarm!=null)quantumWarm.cancelPending(); }
            @Override public void onGestureEnd() {
                if(!nearbyDriverScreenVisible||isCatalogOrder()||ordering||selectingShoppingStop||mapView==null)return;
                boolean pickup="pickup".equals(mode);
                if(!pickup&&!"delivery".equals(mode))return;
                com.google.android.gms.maps.model.LatLng pin=mapView.getCenter();if(pin==null)return;
                if(quantumWarm==null)quantumWarm=new QuantumRouteWarm(TransShopActivityScreenCore.this,BASE_URL);
                quantumWarm.schedulePreview(pickup?pin.latitude:pickupLat,pickup?pin.longitude:pickupLng,
                        pickup?deliveryLat:pin.latitude,pickup?deliveryLng:pin.longitude,shopWaypoints(),false,"titip");
            }
        });
        mapView.initialize(null, new TransivaGoogleMapView.Listener() {
            @Override public void onReady(double lat, double lng) {
                mapReady = true;mapView.setWaypoints(shopWaypoints());
                showDeliveryPoint();
                if (validCoord(pickupLat, pickupLng)) {
                    mapView.setPickup(pickupLat, pickupLng, pickupAddress);
                    mapView.centerOnInitialLocation(pickupLat, pickupLng, 17f);
                } else if (validCoord(deliveryLat, deliveryLng)) {
                    centerMapNearSavedDelivery();
                }
                updateModeUI();
                drawQuotedRoute();
                loadMapPlaces();
                loadOnlineDrivers();
            }
            @Override public void onCenterChanged(double lat, double lng) {
                // Gesture-end only: do not prefetch during programmatic camera moves.
            }
        });
        mapView.setCenterActionListener(() -> {
            if(selectingShoppingStop){addShoppingStop();return;}
            if (!"idle".equals(mode)) setPointFromCenter();
        });

        gpsBtn = smallButton("⌖", "#FFFFFF", "#0B7CFF", "#9DCAFF");
        gpsBtn.setTextSize(18);
        gpsBtn.setContentDescription("Cari lokasi presisi dengan GPS");
        FrameLayout.LayoutParams gpsMapLp = new FrameLayout.LayoutParams(dp(42), dp(42));
        gpsMapLp.gravity = Gravity.BOTTOM | Gravity.END;
        gpsMapLp.setMargins(0, 0, dp(10), dp(10));
        compactShopButton(gpsBtn);
        mapBox.addView(gpsBtn, gpsMapLp);


        /* =========================
         * DRAIV-STYLE BOTTOM CARD
         * ========================= */
        LinearLayout bottomCard = new LinearLayout(this);
        bottomCard.setOrientation(LinearLayout.VERTICAL);
        bottomCard.setPadding(dp(10), dp(6), dp(10), dp(6));
        bottomCard.setBackground(roundStroke("#F8FBFF", "#D7E6F8", dp(14), 1));
        LinearLayout.LayoutParams bottomLp = new LinearLayout.LayoutParams(-1, -2);
        bottomLp.setMargins(0, dp(6), 0, 0);
        root.addView(bottomCard, bottomLp);

        driverAvailabilityText = text("Tidak ada driver yang online", 10, "#B91C1C", true);
        driverAvailabilityText.setGravity(Gravity.CENTER);
        driverAvailabilityText.setPadding(dp(8), dp(5), dp(8), dp(5));
        driverAvailabilityText.setBackground(roundStroke("#FEF2F2", "#FECACA", dp(10), 1));
        driverAvailabilityText.setVisibility(View.GONE);
        LinearLayout.LayoutParams driverAvailabilityLp = new LinearLayout.LayoutParams(-1, -2);
        driverAvailabilityLp.setMargins(0, 0, 0, dp(6));
        bottomCard.addView(driverAvailabilityText, driverAvailabilityLp);

        voucherInput = new EditText(this);
        voucherInput.setSingleLine(true);
        noteInput = shopListInput("",premium?"Daftar barang, satu per baris":"Beli apa di toko pertama? Tulis satu barang per baris.",2000);
        buildShoppingPlan(root);root.removeView(shoppingScroll);root.addView(shoppingScroll,root.indexOfChild(bottomCard));

        LinearLayout quickRow = new LinearLayout(this);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);
        quickRow.setGravity(Gravity.CENTER_VERTICAL);
        bottomCard.addView(quickRow, new LinearLayout.LayoutParams(-1, dp(44)));
        cartDetailText = text("", 11, "#17365D", false);
        cartDetailText.setPadding(dp(10),dp(7),dp(10),dp(7));
        cartDetailText.setBackground(roundStroke("#F0F7FF", "#D7E6F8", dp(10), 1));
        cartDetailText.setVisibility(View.GONE);
        bottomCard.addView(cartDetailText, new LinearLayout.LayoutParams(-1,-2));

        voucherChoiceBtn = smallButton("🏷 Voucher", "#FFFFFF", "#0B3A78", "#C8D9EC");
        noteChoiceBtn = smallButton("List Belanjaan ▾", "#EAF4FF", "#0B3A78", "#C8D9EC");
        paymentChoiceBtn = smallButton("💵 Tunai", "#FFFFFF", "#0B3A78", "#C8D9EC");
        voucherChoiceBtn.setTextSize(10);
        noteChoiceBtn.setTextSize(10);
        paymentChoiceBtn.setTextSize(10);
        compactShopButton(voucherChoiceBtn);compactShopButton(noteChoiceBtn);compactShopButton(paymentChoiceBtn);

        quickRow.addView(voucherChoiceBtn, new LinearLayout.LayoutParams(0, premium?-2:-1, premium?1f:0.95f));
        LinearLayout.LayoutParams noteQuickLp = new LinearLayout.LayoutParams(0, premium?-2:-1, 1f);
        noteQuickLp.setMargins(dp(6), 0, dp(6), 0);
        quickRow.addView(noteChoiceBtn, noteQuickLp);
        quickRow.addView(paymentChoiceBtn, new LinearLayout.LayoutParams(0, -1, premium?1f:1.18f));

        voucherChoiceBtn.setOnClickListener(v -> showVoucherDialog());
        noteChoiceBtn.setOnClickListener(v -> showNoteDialog());
        paymentChoiceBtn.setOnClickListener(v -> showPaymentDialog());

        LinearLayout estimateRow = new LinearLayout(this);
        estimateRow.setOrientation(LinearLayout.HORIZONTAL);
        estimateRow.setGravity(Gravity.CENTER_VERTICAL);
        if(premium)titipEstimate=estimateRow;
        LinearLayout.LayoutParams estimateLp = new LinearLayout.LayoutParams(-1, dp(48));
        estimateLp.setMargins(dp(2), dp(3), dp(2), dp(3));
        bottomCard.addView(estimateRow, estimateLp);

        LinearLayout tripInfo = new LinearLayout(this);
        tripInfo.setOrientation(LinearLayout.VERTICAL);
        tripInfo.setGravity(Gravity.CENTER_VERTICAL);
        estimateRow.addView(tripInfo, new LinearLayout.LayoutParams(0, -1, 1));

        distanceInfoText = text("Rute · -", 11, "#334155", false);
        durationInfoText = text("± -", 11, "#334155", false);
        tripInfo.addView(distanceInfoText, new LinearLayout.LayoutParams(-1,-2));
        distanceInfoText.setOnClickListener(v->chooseRoad());
        distanceInfoText.setContentDescription("Jarak dan pilihan rute");
        durationInfoText.setPadding(0,dp(3),0,0);
        tripInfo.addView(durationInfoText, new LinearLayout.LayoutParams(-1,-2));

        LinearLayout priceBox = new LinearLayout(this);
        priceBox.setOrientation(LinearLayout.VERTICAL);
        priceBox.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        estimateRow.addView(priceBox, new LinearLayout.LayoutParams(0, -1, 1));

        originalPriceText = text("", 10, "#94A3B8", false);
        originalPriceText.setGravity(Gravity.END);
        originalPriceText.setVisibility(View.GONE);
        priceBox.addView(originalPriceText, new LinearLayout.LayoutParams(-1,-2));

        finalPriceText = text("Rp -", 18, "#0B3A78", true);
        finalPriceText.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        priceBox.addView(finalPriceText, new LinearLayout.LayoutParams(-1,-2));

        discountInfoText = text("", 9, "#16A34A", true);
        discountInfoText.setGravity(Gravity.END);
        discountInfoText.setVisibility(View.GONE);
        priceBox.addView(discountInfoText, new LinearLayout.LayoutParams(-1,-2));

        fareText = text("Tarif dihitung dari database", 8, "#64748B", false);
        fareText.setVisibility(View.GONE);
        paymentSummaryText = text("", 11, "#536B83", false);
        paymentSummaryText.setVisibility(View.GONE);
        bottomCard.addView(paymentSummaryText, new LinearLayout.LayoutParams(-1, -2));

        // CTA tetap terlihat di footer dan tidak menutupi rute peta.
        orderBtn = smallButton("Pesan " + shoppingName(), "#0B7CFF", "#FFFFFF", "#0B7CFF");
        compactShopButton(orderBtn);orderBtn.setTextSize(13);orderBtn.setEnabled(false);
        LinearLayout.LayoutParams ctaLp=new LinearLayout.LayoutParams(-1,-2);orderBtn.setMinHeight(dp(48));ctaLp.setMargins(0,dp(3),0,0);bottomCard.addView(orderBtn,ctaLp);

        if(premium){
            SmartRidePremiumUi.card(bottomCard);
            quickRow.getLayoutParams().height=dp(40);
            // Price first, then quick actions as on the ride checkout.
            bottomCard.removeView(estimateRow);
            bottomCard.addView(estimateRow,bottomCard.indexOfChild(quickRow),estimateLp);
            estimateLp.height=-2;
            estimateRow.removeView(priceBox);
            premiumFareStatus=SmartRidePremiumUi.status(this);tripInfo.addView(premiumFareStatus);
            priceBox.setGravity(Gravity.END);originalPriceText.setGravity(Gravity.END);
            discountInfoText.setGravity(Gravity.END);distanceInfoText.setTextSize(12);
            durationInfoText.setPadding(0,0,0,0);estimateLp.setMargins(0,dp(1),0,dp(2));
            SmartRidePremiumUi.price(finalPriceText);
            SmartRidePremiumUi.split(estimateRow,tripInfo,priceBox,SmartRidePremiumUi.payStack(this,paymentChoiceBtn));
            Button details=smallButton("Rincian","#EAF4FF","#173153","#D5E4F7");
            SmartRidePremiumUi.action(details);
            details.setOnClickListener(v->new TransivaAlertDialogBuilder(this)
                    .setTitle("Rincian perjalanan")
                    .setMessage(distanceInfoText.getText()+" · "+durationInfoText.getText()+"\n"+premiumFareStatus.getText()+"\n"+finalPriceText.getText()
                            +(discountInfoText.getVisibility()==View.VISIBLE?"\n"+discountInfoText.getText():""))
                    .setPositiveButton("Selesai",null).show());
            LinearLayout.LayoutParams detailsLp=new LinearLayout.LayoutParams(0,-2,1f);
            detailsLp.leftMargin=dp(3);detailsLp.rightMargin=dp(3);
            quickRow.addView(details,1,detailsLp);
            quickRow.getLayoutParams().height=-2;
            for(Button action:new Button[]{voucherChoiceBtn,noteChoiceBtn,paymentChoiceBtn}){
                SmartRidePremiumUi.action(action);
                action.setPadding(dp(4),dp(3),dp(4),dp(3));
            }
            titipActionIcon(details,R.drawable.ic_booking_receipt,0);
            titipActionIcon(voucherChoiceBtn,R.drawable.ic_booking_voucher,0);
            titipActionIcon(noteChoiceBtn,R.drawable.ic_booking_note,0);
            SmartRidePremiumUi.payment(paymentChoiceBtn,true);
            shopVoucherLabel("Voucher");shopPaymentLabel(false);updateShoppingDetailsLabel();
            titipConfirm=smallButton("Pilih lokasi belanja","#0865E5","#FFFFFF","#0865E5");
            compactShopButton(titipConfirm);DeliveryMapChrome.compact(titipConfirm,dp(44),13);
            titipConfirm.setOnClickListener(v->{closeTitipSearch();mapView.confirmPickerCenter();});
            bottomCard.addView(titipConfirm,new LinearLayout.LayoutParams(-1,dp(44)));
            GradientDrawable blue=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0xFF064FD6,0xFF0878F5});
            blue.setCornerRadius(dp(13));titipConfirm.setBackground(blue);
            GradientDrawable orderBlue=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0xFF064FD6,0xFF0878F5});
            orderBlue.setCornerRadius(dp(13));orderBtn.setBackground(orderBlue);
            SmartRidePremiumUi.primary(orderBtn);
            LinearLayout dock=new LinearLayout(this);dock.setOrientation(LinearLayout.VERTICAL);
            root.removeView(shoppingScroll);root.removeView(bottomCard);
            shoppingScroll.setVerticalScrollBarEnabled(true);
            shoppingScroll.setScrollbarFadingEnabled(false);
            shoppingPlanBox.setPadding(dp(4),dp(4),dp(4),dp(6));
            shoppingPlanBox.setBackgroundColor(Color.TRANSPARENT);
            bottomCard.addView(shoppingScroll,0,new LinearLayout.LayoutParams(-1,-2));
            dock.addView(bottomCard,new LinearLayout.LayoutParams(-1,-2));
            deliveryChrome=new DeliveryMapChrome(this,page,mapBox,topCard,dock,mapView,gpsBtn,
                    ()->!selectingShoppingStop&&"idle".equals(mode));
            Button fit=smallButton("⛶","#FFFFFF","#0B3A78","#D7E6F8");
            compactShopButton(fit);fit.setTextSize(19);fit.setElevation(dp(3));
            fit.setContentDescription("Tampilkan seluruh rute");
            FrameLayout.LayoutParams fitLp=new FrameLayout.LayoutParams(dp(42),dp(42),Gravity.BOTTOM|Gravity.END);
            fitLp.setMargins(0,0,dp(10),dp(10));mapBox.addView(fit,fitLp);
            fit.setOnClickListener(v->{mapView.cancelCheckoutPreview();mapView.fitAll();});
            deliveryChrome.setFitControl(fit);gpsBtn.setElevation(dp(3));

            page.removeView(root);
            page.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
                int panel=Math.max(dp(72),Math.min(dp(230),Math.round((b-t)*.33f)));
                ((DeliveryMapChrome.CappedScroll)shoppingScroll).setCap(panel);
            });
            registerCustomBackNavigation();
        }
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setVisibility(View.GONE);
        FrameLayout.LayoutParams progressLp = new FrameLayout.LayoutParams(dp(50), dp(50));
        progressLp.gravity = Gravity.CENTER;
        page.addView(progressBar, progressLp);

        finalPriceText.setOnClickListener(v->{if(!ordering)requestPaymentQuote();});
        if(!premium)root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(shoppingScroll!=null&&b-t!=ob-ot){int panel=Math.max(dp(80),Math.min(dp(220),Math.round((b-t)*.30f)));android.view.ViewGroup.LayoutParams lp=shoppingScroll.getLayoutParams();if(lp.height!=panel){lp.height=panel;shoppingScroll.setLayoutParams(lp);}}
        });
        setContentView(page);
        CustomerAppSettings.apply(this);
        bindActions();
        updateModeUI();
    }

    protected void showVoucherDialog() {
        RoyaltyVoucherPicker.show(this,royaltyOriginalFare,royaltyOriginalFare,
                voucherInput==null?"":voucherInput.getText().toString(),(code,discount)->{
            if(voucherInput!=null)voucherInput.setText(code);
            shopVoucherLabel(code.isEmpty()?"Voucher":"Voucher dipilih");
            invalidateShopQuote();requestPaymentQuote();
        });
    }

    protected void showNoteDialog() {
        if(shoppingPlanBox!=null)setShoppingPlanExpanded(!shoppingPlanExpanded);
    }

    protected void showPaymentDialog() {
        PaymentMethodRows methods = new PaymentMethodRows(this);
        int checked = paymentMethod.equals("balance") ? 1 : 0;

        new TransivaAlertDialogBuilder(this)
                .setTitle("Pilih metode pembayaran")
                .setSingleChoiceItems(methods, checked, (dialog, which) -> {
                    paymentMethod = which == 1 ? "balance" : "cash";
                    shopPaymentLabel(which==1);
                    dialog.dismiss();
                    requestPaymentQuote();
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    protected void bindActions() {
        pickupBtn.setOnClickListener(v -> {handlePointButtonClick("pickup");if(!isCatalogOrder()&&!ordering&&mapReady)openTitipSearch("pickup");});
        deliveryBtn.setOnClickListener(v -> {handlePointButtonClick("delivery");if(!isCatalogOrder()&&!ordering&&mapReady)openTitipSearch("delivery");});
        gpsBtn.setOnClickListener(v -> goToMyLocation());
        backBtn.setOnClickListener(v -> {if(closeTitipSearch())return;if(!isCatalogOrder()&&shoppingPlanExpanded){setShoppingPlanExpanded(false);return;}finish();});
        orderBtn.setOnClickListener(v -> {
            String key = currentShopQuoteKey();
            if (shopFareGate.hasQuote(key)) createOrder();
            else if (!shopFareGate.isPending(key)) requestPaymentQuote();
        });
        useLinkBtn.setOnClickListener(v -> useGoogleMapLink());
    }

    /** Tombol ringkasan di atas mengaktifkan pemilihan ulang titik terkait. */
    protected void handlePointButtonClick(String requestedMode) {
        if (ordering || !mapReady) return;
        closeTitipSearch();
        selectingShoppingStop = false;
        cameraTouched = true;
        setShoppingPlanExpanded(false);
        mode = requestedMode;
        boolean pickup = "pickup".equals(mode);
        editingDelivery = !pickup;
        double lat = pickup ? pickupLat : deliveryLat;
        double lng = pickup ? pickupLng : deliveryLng;
        if (validCoord(lat, lng)) mapView.centerOnInitialLocation(lat, lng, 17f);
        updateModeUI();
    }

    private void shopVoucherLabel(String label){
        voucherChoiceBtn.setText(isCatalogOrder()?"🏷 "+label:label);
    }
    private void shopPaymentLabel(boolean balance){
        paymentChoiceBtn.setText(isCatalogOrder()?(balance?"💳 Transiva Pay":"💵 Tunai"):(balance?"TransPay":"Tunai"));
    }
    private void titipActionIcon(Button button,int resource,int tint){
        android.graphics.drawable.Drawable icon=getDrawable(resource);
        if(icon==null)return;
        icon=icon.mutate();icon.setBounds(0,0,dp(13),dp(13));
        if(tint!=0)icon.setTint(tint);
        button.setCompoundDrawablesRelative(icon,null,null,null);
        button.setCompoundDrawablePadding(dp(4));
        DeliveryMapChrome.centerAction(button);
    }
    private void setShopPoint(Button button,String title,String address){
        if(isCatalogOrder()){button.setText(title+"\n"+shortAddress(address));return;}
        String label=button==pickupBtn?"Belanja":"Antar";
        SmartRidePremiumUi.endpoint(button,label,address);
        button.setContentDescription(title+", "+address);
    }

    private void premiumPoint(Button b,String fill,String border,int glyph){
        b.setTextColor(0xFF173153);DeliveryMapChrome.compact(b,dp(40),12);
        b.setSingleLine(true);b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setPadding(dp(5),0,dp(5),0);
        b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        b.setBackground(roundStroke(fill,border,dp(11),1));
        android.graphics.drawable.Drawable icon=getDrawable(glyph);
        android.graphics.drawable.Drawable search=getDrawable(R.drawable.ic_smart_search);
        if(icon!=null)icon.setBounds(0,0,dp(15),dp(19));
        if(search!=null)search.setBounds(0,0,dp(14),dp(14));
        b.setCompoundDrawablesRelative(icon,null,search,null);b.setCompoundDrawablePadding(dp(6));
    }

    private void openTitipSearch(String kind){
        if(deliveryChrome==null||ordering||!mapReady)return;
        closeTitipSearch();
        if(titipLinkRow!=null)titipLinkRow.setVisibility(View.GONE);
        titipSearchHost=new LinearLayout(this);titipSearchHost.setOrientation(LinearLayout.VERTICAL);
        titipSearchHost.setPadding(dp(8),dp(5),dp(8),dp(4));
        DeliveryMapChrome.surface(this,titipSearchHost);
        String label="stop".equals(kind)?"Singgah "+(shoppingStops.length()+1):
                "pickup".equals(kind)?"Lokasi belanja":"Tujuan pengantaran";
        titipSearchHost.addView(text(label,12,"#173153",true));
        titipSearch=new TransSendInlinePointSearch(this,titipSearchNetwork,mapView.getCenter(),
                "Cari alamat / link Maps",this::closeTitipSearch,(lat,lng,address)->{
            if(destroyed||ordering||!mapReady||("stop".equals(kind)?!selectingShoppingStop:
                    selectingShoppingStop||!kind.equals(mode)))return;
            closeTitipSearch();
            mapView.centerOnInitialLocation(lat,lng,17f);
        });
        titipSearchHost.addView(titipSearch.view());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(6);
        titipPoints.setVisibility(View.GONE);titipTop.addView(titipSearchHost,lp);
        deliveryChrome.setSearching(true);DeliveryMapChrome.animateIn(titipSearchHost);
        titipSearch.focusForMap();
    }

    private boolean closeTitipSearch(){
        if(titipSearch==null)return false;
        titipSearch.close();titipSearch=null;
        if(titipSearchHost!=null){titipTop.removeView(titipSearchHost);titipSearchHost=null;}
        titipPoints.setVisibility(View.VISIBLE);
        if(deliveryChrome!=null)deliveryChrome.setSearching(false);
        return true;
    }

    @Override public void onBackPressed(){
        if(closeTitipSearch())return;
        if(!isCatalogOrder()&&shoppingPlanExpanded){setShoppingPlanExpanded(false);return;}
        super.onBackPressed();
    }

    protected void loadDeliveryLocation() {
        if (userId <= 0) return;
        applySavedDelivery(CustomerProfileCache.cached(this));
        final java.lang.ref.WeakReference<TransShopActivityScreenCore> weak =
                new java.lang.ref.WeakReference<>(this);
        CustomerProfileCache.fetch(getApplicationContext(), false, user -> {
            TransShopActivityScreenCore screen = weak.get();
            if (screen == null || screen.destroyed || screen.isFinishing() || screen.isDestroyed()
                    || screen.deliveryOverride || screen.ordering || user == null) return;
            screen.applySavedDelivery(user);
        });
    }

    private void applySavedDelivery(JSONObject profile) {
        if (profile == null) return;
        double lat = profile.optDouble("delivery_lat", 0);
        double lng = profile.optDouble("delivery_lng", 0);
        if (!validCoord(lat, lng)) return;
        boolean changed = lat != deliveryLat || lng != deliveryLng;
        deliveryLat = lat;
        deliveryLng = lng;
        deliveryAddress = firstNonEmpty(profile.optString("delivery_address"), shortCoord(lat, lng));
        showDeliveryPoint();
        if ("delivery".equals(mode) && !editingDelivery) finishPointSelection();
        if (mapReady && !cameraTouched && !validCoord(pickupLat, pickupLng)) {
            centerMapNearSavedDelivery();
        }
        if (changed && validCoord(pickupLat, pickupLng)) {
            invalidateShopQuote();
            requestPaymentQuote();
        }
    }

    private void centerMapNearSavedDelivery() {
        // Leave the saved delivery pin visible beside the initial shop picker.
        double offset = deliveryLat > 89 ? -0.0008 : 0.0008;
        mapView.centerOnInitialLocation(deliveryLat + offset, deliveryLng, 17f);
    }

    private void showDeliveryPoint() {
        if (!validCoord(deliveryLat, deliveryLng)) return;
        deliveryText.setText("Pengantaran: " + deliveryAddress);
        setShopPoint(deliveryBtn,"Pengantaran",deliveryAddress);
        mapView.setDelivery(deliveryLat, deliveryLng, deliveryAddress);
    }

    protected void setPointFromCenter() {
        if (ordering || !mapReady) return;
        closeTitipSearch();
        com.google.android.gms.maps.model.LatLng selected = mapView.getCenter();
        if (!validCoord(selected.latitude, selected.longitude)) return;
        cameraTouched = true;
        invalidateShopQuote();
        mapView.clearRoute();
        boolean pickup = "pickup".equals(mode);
        if (pickup) {
            catalogPickup = false;
            pickupLat = selected.latitude;
            pickupLng = selected.longitude;
            pickupAddress = shortCoord(pickupLat, pickupLng);
            pickupText.setText("Belanja di: " + pickupAddress);
            if(isCatalogOrder())pickupBtn.setText("Belanja di sini\n"+pickupAddress);
            else setShopPoint(pickupBtn,"Belanja di sini",pickupAddress);
            mapView.setPickup(pickupLat, pickupLng, pickupAddress);
            resolveAddressAsync(true, pickupLat, pickupLng);
        } else {
            deliveryOverride = true;
            deliveryLat = selected.latitude;
            deliveryLng = selected.longitude;
            deliveryAddress = shortCoord(deliveryLat, deliveryLng);
            showDeliveryPoint();
            resolveAddressAsync(false, deliveryLat, deliveryLng);
        }
        finishPointSelection();
        requestPaymentQuote();
    }

    private void finishPointSelection() {
        editingDelivery = false;
        mode = !validCoord(pickupLat, pickupLng) ? "pickup"
                : !validCoord(deliveryLat, deliveryLng) ? "delivery" : "idle";
        updateModeUI();
    }

    protected void goToMyLocation() {
        if (ordering || !mapReady || gpsPending) return;
        if (checkSelfPermissionCompat(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
            return;
        }
        if (!selectingShoppingStop && "idle".equals(mode)) handlePointButtonClick("delivery");
        final String targetMode = mode;
        final boolean targetStop = selectingShoppingStop;
        cameraTouched = true;
        gpsPending = true;
        gpsBtn.setEnabled(false);
        try {
            TransivaFreshLocation.request(this, new TransivaFreshLocation.Callback() {
                @Override public void onLocation(Location location, boolean fresh) {
                    if (!finishGpsRequest(targetMode, targetStop)) return;
                    if (!fresh || !validCoord(location.getLatitude(), location.getLongitude())) {
                        toastDialog("Titik GPS terbaru belum ditemukan. Coba lagi atau geser peta.");
                        return;
                    }
                    mapView.centerOnInitialLocation(location.getLatitude(), location.getLongitude(), 18f);
                    if (!location.hasAccuracy() || location.getAccuracy() > 35f) {
                        toastDialog("Akurasi GPS masih rendah. Periksa titik di peta sebelum memilih.");
                    }
                }
                @Override public void onFailure(String message) {
                    if (finishGpsRequest(targetMode, targetStop)) toastDialog(message);
                }
            });
        } catch (RuntimeException error) {
            if (finishGpsRequest(targetMode, targetStop)) toastDialog("GPS tidak tersedia di perangkat ini.");
        }
    }

    private boolean finishGpsRequest(String targetMode, boolean targetStop) {
        if (destroyed || isFinishing() || !gpsPending) return false;
        gpsPending = false;
        gpsBtn.setEnabled(true);
        return !ordering && targetMode.equals(mode) && targetStop == selectingShoppingStop;
    }

    /** Applies a WhatsApp/Google Maps location received through SharedLocationActivity. */
    protected void applySharedLocationIntent() {
        Intent intent = getIntent();
        if (intent == null) return;

        String shared = intent.getStringExtra("shared_location_uri");
        String role = intent.getStringExtra("shared_location_role");
        if (shared == null || shared.trim().isEmpty()) return;

        final boolean asPickup = "pickup".equalsIgnoreCase(role);
        final String rawLocation = shared.trim();
        setLoading(true);

        featureRuntime.execute(() -> {
            String resolved = rawLocation;
            try {
                if (resolved.startsWith("geo:")) {
                    resolved = resolved.substring(4);
                }

                if (resolved.contains("maps.app.goo.gl") || resolved.contains("goo.gl/maps")) {
                    JSONObject response = postJson(
                            RESOLVE_MAPS_URL,
                            new JSONObject().put("url", resolved)
                    );
                    if (response.optBoolean("success", false)
                            && !response.optString("url", "").isEmpty()) {
                        resolved = response.optString("url");
                    }
                }

                final double[] coordinate = extractLatLng(resolved);
                featureRuntime.post(mainHandler, () -> {
                    setLoading(false);
                    if (coordinate == null || !validCoord(coordinate[0], coordinate[1])) {
                        toastDialog("Lokasi dari WhatsApp/Google Maps tidak bisa dibaca.");
                        return;
                    }

                    invalidateShopQuote();
                    selectingShoppingStop = false;
                    if (asPickup) {
                        pickupLat = coordinate[0];
                        pickupLng = coordinate[1];
                        pickupAddress = shortCoord(pickupLat, pickupLng);
                        pickupText.setText("Belanja di: " + pickupAddress);
                        setShopPoint(pickupBtn,"Belanja di sini","Mencari alamat...");
                        mode = "pickup";
                        if (mapView != null) {
                            mapView.setPickup(pickupLat, pickupLng, pickupAddress);
                            mapView.moveTo(pickupLat, pickupLng, 17f);
                        }
                        resolveAddressAsync(true, pickupLat, pickupLng);
                    } else {
                        deliveryOverride = true;
                        deliveryLat = coordinate[0];
                        deliveryLng = coordinate[1];
                        deliveryAddress = shortCoord(deliveryLat, deliveryLng);
                        deliveryText.setText("Pengantaran: " + deliveryAddress);
                        setShopPoint(deliveryBtn,"Pengantaran","Mencari alamat...");
                        mode = "delivery";
                        if (mapView != null) {
                            mapView.setDelivery(deliveryLat, deliveryLng, deliveryAddress);
                            mapView.moveTo(deliveryLat, deliveryLng, 17f);
                        }
                        resolveAddressAsync(false, deliveryLat, deliveryLng);
                    }
                    finishPointSelection();
                    requestPaymentQuote();
                });
            } catch (Exception ignored) {
                featureRuntime.post(mainHandler, () -> {
                    setLoading(false);
                    toastDialog("Gagal membuka lokasi yang dibagikan.");
                });
            }
        }, () -> { Exception ignored = new java.util.concurrent.RejectedExecutionException("Antrean penuh atau waktu tunggu habis"); 
                featureRuntime.post(mainHandler, () -> {
                    setLoading(false);
                    toastDialog("Gagal membuka lokasi yang dibagikan.");
                });
             });
    }

    protected void useGoogleMapLink() {
        String link = googleMapInput.getText().toString().trim();
        if (link.length() == 0) {
            toastDialog("Masukkan link Google Maps lokasi belanja terlebih dahulu.");
            return;
        }
        hideKeyboard();
        setLoading(true);
        featureRuntime.execute(() -> {
            String finalLink = link;
            try {
                if (link.contains("maps.app.goo.gl") || link.contains("goo.gl/maps")) {
                    JSONObject res = postJson(RESOLVE_MAPS_URL, new JSONObject().put("url", link));
                    if (res.optBoolean("success", false) && res.optString("url", "").length() > 0) finalLink = res.optString("url");
                }
                double[] c = extractLatLng(finalLink);
                featureRuntime.post(mainHandler, () -> {
                    setLoading(false);
                    if (c == null || !validCoord(c[0], c[1])) { toastDialog("Link Google Maps tidak bisa dibaca."); return; }
                    invalidateShopQuote();
                    pickupLat = c[0]; pickupLng = c[1]; pickupAddress = shortCoord(pickupLat, pickupLng);
                    pickupText.setText("Belanja di: " + pickupAddress);
                    setShopPoint(pickupBtn,"Belanja di sini","Mencari alamat...");
                    googleMapInput.setText("");
                    if (mapView != null) { mapView.setPickup(pickupLat, pickupLng, pickupAddress); mapView.moveTo(pickupLat, pickupLng, 17f); }
                    resolveAddressAsync(true, pickupLat, pickupLng);
                    selectingShoppingStop = false;
                    finishPointSelection();
                    requestPaymentQuote();
                });
            } catch (Exception e) {
                featureRuntime.post(mainHandler, () -> { setLoading(false); toastDialog("Gagal membaca link Google Maps."); });
            }
        }, () -> { Exception e = new java.util.concurrent.RejectedExecutionException("Antrean penuh atau waktu tunggu habis"); 
                featureRuntime.post(mainHandler, () -> { setLoading(false); toastDialog("Gagal membaca link Google Maps."); });
             });
    }

    protected double[] extractLatLng(String link) {
        try {
            String decoded = java.net.URLDecoder.decode(link, "UTF-8");
            String[] patterns = new String[]{
                    "[?&]q=(-?\\d+(?:\\.\\d+)?),\\s*(-?\\d+(?:\\.\\d+)?)",
                    "@(-?\\d+(?:\\.\\d+)?),\\s*(-?\\d+(?:\\.\\d+)?)",
                    "!3d(-?\\d+(?:\\.\\d+)?)!4d(-?\\d+(?:\\.\\d+)?)",
                    "(-?\\d+(?:\\.\\d+)?),\\s*(-?\\d+(?:\\.\\d+)?)"
            };
            for (String p : patterns) {
                Matcher m = Pattern.compile(p).matcher(decoded);
                if (m.find()) return new double[]{Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2))};
            }
        } catch (Exception ignored) {}
        return null;
    }


    protected void resolveAddressAsync(boolean isPickup, double lat, double lng) {
        featureRuntime.execute(() -> {
            String address = buildSmartAddress(lat, lng);

            featureRuntime.post(mainHandler, () -> {
                if (destroyed) return;
                if (isPickup ? (Double.compare(lat,pickupLat)!=0 || Double.compare(lng,pickupLng)!=0)
                        : (Double.compare(lat,deliveryLat)!=0 || Double.compare(lng,deliveryLng)!=0)) return;

                if (isPickup) {
                    pickupAddress = address;
                    renderShoppingPlan();
                    pickupText.setText("Belanja di: " + address);
                    setShopPoint(pickupBtn,"Belanja di "+(catalogPickup?catalogStoreName:"sini"),address);
                    if (mapView != null) mapView.setPickup(pickupLat, pickupLng, address);
                } else {
                    deliveryAddress = address;
                    deliveryText.setText("Pengantaran: " + address);
                    setShopPoint(deliveryBtn,"Pengantaran",address);
                    if (mapView != null) mapView.setDelivery(deliveryLat, deliveryLng, address);
                }

            });
        }, () -> featureRuntime.post(mainHandler, () -> { setLoading(false);toastDialog("Sistem sedang sibuk. Coba lagi."); }));
    }

    protected String buildSmartAddress(double lat, double lng) {
        String nearName = findNearestPlaceName(lat, lng);
        String roadName = reverseAddress(lat, lng);

        if (nearName.length() > 0 && roadName.length() > 0) {
            return "Dekat " + nearName + ", " + roadName;
        }

        if (nearName.length() > 0) {
            return "Dekat " + nearName;
        }

        if (roadName.length() > 0) {
            return roadName;
        }

        return String.format(Locale.US, "%.6f, %.6f", lat, lng);
    }

    protected String reverseAddress(double lat, double lng) {
        return new CustomerGeocodingRepository(this).reverse(lat, lng);
    }

    protected String findNearestPlaceName(double lat, double lng) {
        String food = findNearestFromUrl(GET_BUSINESSES_URL + "?lat=" + lat + "&lng=" + lng
                + "&radius_km=0.2&limit=12", "businesses", lat, lng, 150);
        if (food.length() > 0) return food;

        String laundry = findNearestFromUrl(GET_LAUNDRIES_URL, "laundries", lat, lng, 150);
        if (laundry.length() > 0) return laundry;

        return "";
    }

    protected String findNearestFromUrl(String urlText, String arrayKey, double lat, double lng, double maxMeter) {
        try {
            JSONObject res = getJson(urlText + (urlText.contains("?") ? "&" : "?") + "v=" + System.currentTimeMillis());

            if (!res.optBoolean("success", false)) return "";

            JSONArray arr = res.optJSONArray(arrayKey);
            if (arr == null) return "";

            String bestName = "";
            double bestDistance = maxMeter;

            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item == null) continue;

                double itemLat = item.optDouble("latitude", 0);
                double itemLng = item.optDouble("longitude", 0);

                if (!validCoord(itemLat, itemLng)) continue;

                double d = distanceMeter(lat, lng, itemLat, itemLng);

                if (d <= bestDistance) {
                    bestDistance = d;
                    bestName = firstNonEmpty(
                            item.optString("name", ""),
                            item.optString("business_name", ""),
                            item.optString("title", "")
                    );
                }
            }

            return bestName;
        } catch (Exception ignored) {
            return "";
        }
    }

    protected void loadMapPlaces() {
        if (!mapReady || mapView == null) return;
        com.google.android.gms.maps.model.LatLng center = mapView.getCenter();
        if (!validCoord(center.latitude, center.longitude)) return;
        String query = "?lat=" + center.latitude + "&lng=" + center.longitude + "&radius_km=10&limit=50";
        featureRuntime.executeLatest("shop-nearby-places", CustomerLoadingCoordinator.CONTENT, () -> {
            try {
                JSONObject food = getJson(GET_BUSINESSES_URL + query);
                if (!food.optBoolean("success")) return;
                JSONObject laundry = getJson(GET_LAUNDRIES_URL + "?v=" + System.currentTimeMillis());

                featureRuntime.post(mainHandler, () -> {
                    if (destroyed || !mapReady) return;

                    if (mapView != null) mapView.clearPlaces();
                    drawPlaces(food.optJSONArray("businesses"), "TransFood");
                    drawPlaces(laundry.optJSONArray("laundries"), "TransLaundry");
                });
            } catch (Exception ignored) {}
        }, () -> { Exception ignored = new java.util.concurrent.RejectedExecutionException("Antrean penuh atau waktu tunggu habis");  });
    }

    protected void drawPlaces(JSONArray arr, String type) {
        if (arr == null) return;

        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item == null) continue;

            double lat = item.optDouble("latitude", 0);
            double lng = item.optDouble("longitude", 0);

            if (!validCoord(lat, lng)) continue;

            String name = firstNonEmpty(
                    item.optString("name", ""),
                    item.optString("business_name", ""),
                    type
            );

            String address = firstNonEmpty(
                    item.optString("address", ""),
                    item.optString("category", ""),
                    ""
            );

            if (mapView != null) mapView.addMerchantPlace(lat, lng, name,
                    CustomerMerchantMarker.title(item.optString("account_category"), type), address, item, false);
        }
    }



    private QuantumPresenceController quantumPresence;
    private QuantumRouteWarm quantumWarm;
    private final Runnable refreshNearbyDrivers = this::loadOnlineDrivers;
    private boolean nearbyDriverScreenVisible;

    protected void loadOnlineDrivers() {
        mainHandler.removeCallbacks(refreshNearbyDrivers);
        if (destroyed || !nearbyDriverScreenVisible || !mapReady) return;
        if(!isCatalogOrder()){
            if(mapView==null)return;
            if(quantumPresence==null)quantumPresence=new QuantumPresenceController(this,mapView,BASE_URL,
                ()->new double[]{validCoord(pickupLat,pickupLng)?pickupLat:deliveryLat,validCoord(pickupLat,pickupLng)?pickupLng:deliveryLng},
                ()->false,(label,kind)->{
                    if(driverAvailabilityText==null)return;
                    driverAvailabilityText.setText("●  "+label);driverAvailabilityText.setVisibility(View.VISIBLE);
                    driverAvailabilityText.setTextColor(Color.parseColor(kind==1?"#166534":kind==0?"#B91C1C":"#925A10"));
                    driverAvailabilityText.setBackground(roundStroke(kind==1?"#ECFDF3":kind==0?"#FFF2F2":"#FFF8E8",kind==1?"#C5EBD4":kind==0?"#F5D0D1":"#F4E2B8",dp(10),1));
                });
            quantumPresence.start();return;
        }
        mainHandler.postDelayed(refreshNearbyDrivers, 15000);
        double latitude = validCoord(pickupLat, pickupLng) ? pickupLat : deliveryLat;
        double longitude = validCoord(pickupLat, pickupLng) ? pickupLng : deliveryLng;
        if (!validCoord(latitude, longitude)) return;

        featureRuntime.executeLatest("shop-nearby-drivers", CustomerLoadingCoordinator.CONTENT, () -> {
            try {
                String url = GET_ONLINE_DRIVERS_URL + "?type=bike&lat=" + latitude
                        + "&lng=" + longitude + "&radius_km=10&limit=8";
                JSONObject res = getJson(url);
                JSONArray arr = res.optJSONArray("drivers");

                featureRuntime.post(mainHandler, () -> {
                    double currentLat = validCoord(pickupLat, pickupLng) ? pickupLat : deliveryLat;
                    double currentLng = validCoord(pickupLat, pickupLng) ? pickupLng : deliveryLng;
                    if (destroyed || !mapReady || !nearbyDriverScreenVisible
                            || distanceMeter(latitude, longitude, currentLat, currentLng) > 150) return;

                    if (mapView != null && isCatalogOrder()) mapView.clearOnlineDrivers();

                    int onlineCount = arr == null ? 0 : arr.length();
                    int availableCount = 0;
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject driver = arr.optJSONObject(i);
                            if (driver != null && !isDriverBusy(driver)) availableCount++;
                        }
                    }
                    boolean noDriversOnline = onlineCount == 0;
                    boolean allDriversBusy = onlineCount > 0 && availableCount == 0;
                    if (driverAvailabilityText != null && (isCatalogOrder() || arr != null)) {
                        driverAvailabilityText.setVisibility((noDriversOnline || allDriversBusy) ? View.VISIBLE : View.GONE);
                        if (noDriversOnline) {
                            driverAvailabilityText.setText(isCatalogOrder()?"Semua driver menjalankan tugas, orderan tetap kami terima":"Belum ada driver sekitar · Pesanan tetap diterima");
                            driverAvailabilityText.setTextColor(Color.parseColor("#B45309"));
                            driverAvailabilityText.setBackground(roundStroke("#FFF7ED", "#FED7AA", dp(10), 1));
                        } else if (allDriversBusy) {
                            driverAvailabilityText.setText(isCatalogOrder()?"Semua driver menjalankan tugas, orderan tetap kami terima":"Driver sedang sibuk · Pesanan tetap diterima");
                            driverAvailabilityText.setTextColor(Color.parseColor("#1D4ED8"));
                            driverAvailabilityText.setBackground(roundStroke("#EFF6FF", "#BFDBFE", dp(10), 1));
                        }
                    }

                    if(!isCatalogOrder()){
                        if(arr==null)return; // failed/partial response must not erase existing markers
                        java.util.List<TransivaGoogleMapView.RideDriverFrame> frames=new java.util.ArrayList<>();
                        for(int i=0;i<arr.length();i++){
                            JSONObject d=arr.optJSONObject(i);if(d==null)continue;
                            double lat=d.optDouble("latitude",0),lng=d.optDouble("longitude",0);
                            if(!validCoord(lat,lng))continue;
                            String key=RideMapMotion.driverKey(d.optString("driver_id",""),d.optString("id",""),d.optString("username",""),lat,lng);
                            double bearing=RideMapMotion.firstBearing(d.optDouble("bearing",Double.NaN),d.optDouble("heading",Double.NaN),d.optDouble("rotation",Double.NaN));
                            frames.add(new TransivaGoogleMapView.RideDriverFrame(key,lat,lng,bearing,firstNonEmpty(d.optString("name"),d.optString("username"),"Driver"),false));
                        }
                        if(mapView!=null)mapView.setRideDriverFrames(frames);
                        return;
                    }
                    if (arr == null) return;

                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject d = arr.optJSONObject(i);
                        if (d == null) continue;

                        double lat = d.optDouble("latitude", 0);
                        double lng = d.optDouble("longitude", 0);

                        if (!validCoord(lat, lng)) continue;

                        String name = firstNonEmpty(
                                d.optString("name", ""),
                                d.optString("username", ""),
                                "Driver"
                        );

                        if (mapView != null) mapView.addOnlineDriver(lat, lng, name, false);
                    }
                });
            } catch (Exception ignored) {}
        }, null);
    }

    protected JSONObject getJson(String urlText) throws Exception {
        return TransivaHttpRepository.getJson(this, urlText, TIMEOUT_MS);
    }

    protected double distanceMeter(double lat1, double lng1, double lat2, double lng2) {
        return CustomerGeoMath.distanceMeters(lat1, lng1, lat2, lng2);
    }

    protected String refreshAuthToken() {
        try {
            String latest = new SessionManager(this).getToken();
            if (latest != null && !latest.trim().isEmpty()) {
                authToken = latest.trim();
            }
        } catch (Exception ignored) {}
        return authToken == null ? "" : authToken.trim();
    }

    protected boolean ensureAuthTokenForOrder() {
        if (!refreshAuthToken().isEmpty()) return true;
        toastDialog("Sesi login tidak memiliki token autentikasi. Silakan login ulang sekali untuk memperbarui sesi.");
        return false;
    }

    private String acceptedShopQuoteToken="";

    protected void createOrder() {
        if (ordering) return;
        if (getIntent().hasExtra("transshop_store_json") && catalogCheckout == null) {
            toastDialog("Keranjang belum dapat dibaca. Kembali ke katalog.");
            return;
        }
        if (catalogCheckout != null && shoppingStops.length() > 0) {
            toastDialog("Checkout katalog hanya untuk satu toko. Hapus persinggahan tambahan atau gunakan TransTitip.");
            return;
        }
        if (selectingShoppingStop || !"idle".equals(mode)) {
            toastDialog("Konfirmasi titik yang sedang dipilih di peta terlebih dahulu.");
            return;
        }

        if (userId <= 0) {
            readUser();
        }

        if (userId <= 0) {
            toastDialog("User ID tidak ditemukan. Silakan login ulang.");
            return;
        }

        if (!ensureAuthTokenForOrder()) {
            return;
        }

        if (!validCoord(pickupLat, pickupLng)) {
            toastDialog("Pilih lokasi belanja terlebih dahulu.");
            return;
        }

        if (!validCoord(deliveryLat, deliveryLng)) {
            toastDialog("Pilih lokasi pengantaran di peta terlebih dahulu.");
            return;
        }

        if(!shopFareGate.hasQuote(currentShopQuoteKey())) { if(!shopFareGate.isPending(currentShopQuoteKey()))requestPaymentQuote(); return; }
        String shoppingList = noteInput == null ? "" : noteInput.getText().toString().trim();
        if (catalogCheckout == null && shoppingList.isEmpty()) {
            setShoppingPlanExpanded(true);
            toastDialog("Isi List Belanjaan untuk toko pertama.");
            return;
        }

        if(shoppingStops.length()>allowedShoppingStops){toastDialog("Batas layanan saat ini "+allowedShoppingStops+" persinggahan. Hapus titik tambahan terlebih dahulu.");return;}
        readStopDrafts();for(int i=0;i<shoppingStops.length();i++)if(shoppingStops.optJSONObject(i).optString("note").trim().isEmpty()){setShoppingPlanExpanded(true);toastDialog("Isi List Belanjaan untuk Singgah "+(i+1)+" terlebih dahulu.");return;}
        final JSONArray submittedStops=shopWaypoints();
        final JSONObject submittedPlan=shopPlanPayload();
        String budget = shoppingBudgetInput == null ? restoredShoppingBudget : shoppingBudgetInput.getText().toString().trim();
        if (!budget.isEmpty()) {
            try {
                int amount = Integer.parseInt(budget);
                if (amount <= 0 || amount > 999999999) throw new NumberFormatException();
                submittedPlan.put("goods_budget", amount);
            } catch (NumberFormatException | org.json.JSONException invalid) {
                setShoppingPlanExpanded(true);
                toastDialog("Isi plafon barang dengan nominal lebih dari Rp0.");
                return;
            }
        }
        final double submittedPickupLat=pickupLat,submittedPickupLng=pickupLng,submittedDeliveryLat=deliveryLat,submittedDeliveryLng=deliveryLng;
        final String submittedPickupAddress=pickupAddress,submittedDeliveryAddress=deliveryAddress,submittedPayment=paymentMethod;
        final String submittedVoucher=voucherInput==null?"":voucherInput.getText().toString().trim().toUpperCase(Locale.US);
        final int submittedUserId=userId;final String submittedUsername=username;
        final String submittedRouteHash=quotedRoute==null?"":quotedRoute.hash;
        final String submittedQuoteToken=acceptedShopQuoteToken;
        if(submittedQuoteToken.isEmpty()){requestPaymentQuote();toastDialog("Hitung ulang dan periksa tarif sebelum memesan.");return;}
        ordering = true;
        shopFareGate.invalidate();
        setLoading(true);
        orderBtn.setEnabled(false);
        orderBtn.setText("Proses...");

        featureRuntime.executeOrder(() -> {
            try {
                String orderId = "ORD-" + System.currentTimeMillis();

                JSONObject pickup = new JSONObject();
                pickup.put("latitude", submittedPickupLat);
                pickup.put("longitude", submittedPickupLng);
                pickup.put("address", firstNonEmpty(submittedPickupAddress, "Lokasi Belanja"));

                JSONObject delivery = new JSONObject();
                delivery.put("latitude", submittedDeliveryLat);
                delivery.put("longitude", submittedDeliveryLng);
                delivery.put("address", firstNonEmpty(submittedDeliveryAddress, "Lokasi Pengantaran"));

                JSONObject userLocation = new JSONObject();
                userLocation.put("latitude", submittedPickupLat);
                userLocation.put("longitude", submittedPickupLng);

                JSONObject payload = new JSONObject();
                payload.put("id", orderId);
                payload.put("user_id", submittedUserId);
                payload.put("username", submittedUsername);
                payload.put("customer", submittedUsername);
                payload.put("order_type", "TransShop");
                payload.put("quote_token",submittedQuoteToken);
                if(!submittedRouteHash.isEmpty())payload.put("route_hash",submittedRouteHash);
                payload.put("driver_type", "bike");
                payload.put("service_type", "TransShop");
                payload.put("service_name", "TransShop");
                payload.put("price_mode", "server");
                payload.put("pickup", pickup);
                payload.put("delivery", delivery);
                payload.put("pickup_address", firstNonEmpty(submittedPickupAddress, "Lokasi Belanja"));
                payload.put("delivery_address", firstNonEmpty(submittedDeliveryAddress, "Lokasi Pengantaran"));
                payload.put("userLocation", userLocation);
                payload.put("note", shoppingList);
                payload.put("waypoints",submittedStops);payload.put("shopping_plan",submittedPlan);
                payload.put("shopping_origin", catalogCheckout == null ? "manual" : "catalog");
                if (catalogCheckout != null) payload.put("catalog_checkout", catalogCheckout);
                payload.put("payment_method", submittedPayment);
                payload.put("voucher_code", submittedVoucher);

                JSONObject res = ReliableOrderClient.create(this, CREATE_ORDER_URL, payload, TransivaHttpRepository.CHECKOUT_ORDER_TIMEOUT_MS);
                featureRuntime.post(mainHandler, () -> {
                    if(res.optBoolean("success",false)){
                        pickupLat=submittedPickupLat;pickupLng=submittedPickupLng;deliveryLat=submittedDeliveryLat;deliveryLng=submittedDeliveryLng;
                        pickupAddress=submittedPickupAddress;deliveryAddress=submittedDeliveryAddress;paymentMethod=submittedPayment;
                    }
                    handleOrderResult(res);
                });
            } catch (Exception e) {
                featureRuntime.post(mainHandler, () -> {
                    resetOrderButton();
                    if (e instanceof TransivaHttpRepository.ServerResponseException &&
                            showCatalogReview(((TransivaHttpRepository.ServerResponseException) e).response)) return;
                    if(CustomerOrderQuotePolicy.refreshRequired(e))requestPaymentQuote();
                    if (!RideOrderRecoveryPrompt.show(this, CREATE_ORDER_URL)) toastDialog(ReliableOrderClient.failureMessage(e));
                });
            }
        }, () -> { Exception e = new java.util.concurrent.RejectedExecutionException("Antrean penuh atau waktu tunggu habis"); 
                featureRuntime.post(mainHandler, () -> {
                    resetOrderButton();
                    if(CustomerOrderQuotePolicy.refreshRequired(e))requestPaymentQuote();
                    toastDialog(ReliableOrderClient.failureMessage(e));
                });
             });
    }

    protected void handleOrderResult(JSONObject res) {
        resetOrderButton();

        if (res == null || !res.optBoolean("success", false)) {
            if (showCatalogReview(res)) return;
            if(CustomerOrderQuotePolicy.refreshRequired(res))requestPaymentQuote();
            String msg = res != null
                    ? res.optString("message", "Gagal membuat order motor.")
                    : "Gagal membuat order motor.";
            toastDialog(msg);
            return;
        }

        String orderId = firstNonEmpty(res.optString("order_id", ""), res.optString("id", ""));
        if (orderId.length() == 0) {
            toastDialog("Order berhasil, tetapi ID order tidak ditemukan.");
            return;
        }

        if (res.optBoolean("recovered_previous_attempt")) {
            RideOrderRecoveryPrompt.result(this, orderId, "Pesanan " + orderId + " sudah tercatat.");
            return;
        }
        getSharedPreferences("transiva", MODE_PRIVATE).edit()
                .putString("active_order_id", orderId)
                .putString("active_order_source", "orders")
                .putString("active_order_type", "TransShop")
                .putString("active_driver_type", "bike")
                .putString("active_service_name", "TransShop")
                .putString("pickup_lat", String.valueOf(pickupLat))
                .putString("pickup_lng", String.valueOf(pickupLng))
                .putString("delivery_lat", String.valueOf(deliveryLat))
                .putString("delivery_lng", String.valueOf(deliveryLng))
                .putString("pickup_address", firstNonEmpty(pickupAddress, "Lokasi Belanja"))
                .putString("delivery_address", firstNonEmpty(deliveryAddress, "Lokasi Pengantaran"))
                .putString("active_order_price", res.optString("price", ""))
                .putString("active_order_payment_method", res.optString("payment_method", paymentMethod))
                .putString("active_order_voucher", res.optString("voucher_code", ""))
                .apply();

        try {
            Intent i = new Intent(this, SearchDriverActivity.class);
            i.putExtra("order_id", orderId);
            i.putExtra("active_order_id", orderId);
            i.putExtra("order_source", "orders");
            i.putExtra("active_driver_type", "bike");
            i.putExtra("driver_type", "bike");
            i.putExtra("active_order_type", "TransShop");
            i.putExtra("pickup_lat", String.valueOf(pickupLat));
            i.putExtra("pickup_lng", String.valueOf(pickupLng));
            i.putExtra("delivery_lat", String.valueOf(deliveryLat));
            i.putExtra("delivery_lng", String.valueOf(deliveryLng));
            i.putExtra("pickup_address", firstNonEmpty(pickupAddress, "Lokasi Belanja"));
            i.putExtra("delivery_address", firstNonEmpty(deliveryAddress, "Lokasi Pengantaran"));
            CustomerPageTransition.openWithFade(this, i);
            ReliableOrderClient.acknowledgeRide(this, orderId);
            finish();
        } catch (Exception e) {
            toastDialog("Pesanan " + shoppingName() + " berhasil dibuat. ID: " + orderId);
        }
    }

    private boolean nextShopFullSearch;
    protected void requestPaymentQuote() {
        if (ordering || destroyed) return;
        if(quantumWarm!=null)quantumWarm.handoff(pickupLat,pickupLng,deliveryLat,deliveryLng,shopWaypoints(),false);
        final String quoteKey = currentShopQuoteKey();
        if (shopFareGate.isPending(quoteKey)) return;
        final long quoteTicket = shopFareGate.begin(quoteKey);
        SmartRidePremiumUi.status(premiumFareStatus,false,true);
        final boolean fullSearch=nextShopFullSearch;nextShopFullSearch=false;
        final double quotePickupLat=pickupLat, quotePickupLng=pickupLng;
        final double quoteDeliveryLat=deliveryLat, quoteDeliveryLng=deliveryLng;
        final JSONArray quoteStops=shopWaypoints();
        final String requestedRouteKey=routeChoiceKey();
        final String requestedRouteChoice=routeChoice.requestedChoice(requestedRouteKey);
        final String quotePaymentMethod=paymentMethod;
        final String quoteVoucher=voucherInput==null?"":voucherInput.getText().toString().trim().toUpperCase(Locale.US);
        if (orderBtn != null) {
            orderBtn.setEnabled(false);
            orderBtn.setText("Menghitung ongkir…");
        }
        acceptedShopQuoteToken = "";
        quotedRoute = null;
        if (mapView != null) mapView.clearRoute();
        if(originalPriceText!=null)originalPriceText.setVisibility(View.GONE);
        if(discountInfoText!=null)discountInfoText.setVisibility(View.GONE);
        if (!validCoordinate(quotePickupLat, quotePickupLng)
                || !validCoordinate(quoteDeliveryLat, quoteDeliveryLng)) {
            if (paymentSummaryText != null) {
                paymentSummaryText.setText("Pilih lokasi belanja dan pengantaran untuk menghitung ongkir");
            }
            if (distanceInfoText != null) distanceInfoText.setText("Rute · -");
            if (durationInfoText != null) durationInfoText.setText("± -");
            SmartRidePremiumUi.status(premiumFareStatus,false,false);
            if (finalPriceText != null) finalPriceText.setText("Rp -");
            if (originalPriceText != null) originalPriceText.setVisibility(View.GONE);
            if (discountInfoText != null) discountInfoText.setVisibility(View.GONE);
            return;
        }

        distanceInfoText.setText("Rute · Memverifikasi…");
        if(mapView!=null)mapView.beginRoutePreparation();
        durationInfoText.setText("—");
        finalPriceText.setText("Menghitung...");
        finalPriceText.setTextColor(Color.parseColor("#64748B"));
        paymentSummaryText.setVisibility(View.GONE);

        if(isCatalogOrder())featureRuntime.executeLatest("shop-fare-preview",CustomerLoadingCoordinator.PREFETCH,()->{
            try{
                JSONObject input=new JSONObject().put("pricing_only",true).put("service_type","Transbike").put("pickup_lat",quotePickupLat).put("pickup_lng",quotePickupLng);
                JSONObject r=TransivaHttpRepository.postJson(this,PAYMENT_QUOTE_URL,input,5000);
                if(!r.optBoolean("success")||!r.optBoolean("pricing_only")||!"Transbike".equals(r.optString("service_type")))return;
                long preview=InstantRideEstimate.estimate(r.optJSONObject("pricing_policy"),InstantRideEstimate.directKm(quotePickupLat,quotePickupLng,quoteDeliveryLat,quoteDeliveryLng,quoteStops),quoteStops.length());
                featureRuntime.post(mainHandler,()->{if(preview>0&&isShopQuoteCurrent(quoteTicket,quoteKey)&&shopFareGate.isPending(quoteKey)){finalPriceText.setText("Est. Rp "+formatMoney((int)preview));distanceInfoText.setText("Jarak langsung · belum termasuk diskon");}});
            }catch(Exception ignored){}
        },()->{});
        final long quantumQuoteEnqueued=android.os.SystemClock.elapsedRealtime();
        final CustomerTransportSession quantumQuoteOwner=CustomerTransportSession.capture(this);
        featureRuntime.executeLatest("shop-fare-quote",CustomerLoadingCoordinator.CHECKOUT,() -> {
            try {
                JSONObject payload = new JSONObject();

                JSONObject pickup = new JSONObject();
                pickup.put("latitude", quotePickupLat);
                pickup.put("longitude", quotePickupLng);

                JSONObject delivery = new JSONObject();
                delivery.put("latitude", quoteDeliveryLat);
                delivery.put("longitude", quoteDeliveryLng);

                payload.put("pickup", pickup);
                payload.put("delivery", delivery);

                // Field datar ditambahkan untuk kompatibilitas endpoint lama/hosting cache.
                payload.put("pickup_lat", quotePickupLat);
                payload.put("pickup_lng", quotePickupLng);
                payload.put("delivery_lat", quoteDeliveryLat);
                payload.put("delivery_lng", quoteDeliveryLng);
                payload.put("waypoints",quoteStops);
                payload.put("service_type", "Transbike");
                payload.put("payment_method", quotePaymentMethod);
                payload.put("voucher_code", quoteVoucher);
                payload.put("include_route_geometry", true);
                payload.put("route_origin","titip");
                payload.put("routing_client",100);
                payload.put("quick_checkout",!fullSearch);
                payload.put("full_route_search",fullSearch);
                if(!requestedRouteChoice.isEmpty())payload.put("route_choice",requestedRouteChoice);

                JSONObject res = TransivaHttpRepository.checkoutQuote(this,PAYMENT_QUOTE_URL,payload,quantumQuoteOwner,quantumQuoteEnqueued);
                SmartRoutingQuote route = SmartRoutingQuote.parse(res,"motor",quoteStops.length());

                featureRuntime.post(mainHandler, () -> {
                    if (!isShopQuoteCurrent(quoteTicket, quoteKey)) return;

                    if (!res.optBoolean("success", false)) {
                        showShopQuoteRetry(quoteTicket, res.optString("message", "Ongkir belum dapat dihitung."));
                        return;
                    }

                    JSONObject currentStopRule=res.optJSONObject("stop_pricing");if(currentStopRule!=null){shoppingStopRule=currentStopRule;allowedShoppingStops=CustomerStopPricing.maxStops(currentStopRule);if(shoppingTariffText!=null)shoppingTariffText.setText(shopTariffLabel());updateShoppingStopButton();}
                    int original = jsonInt(
                            res,
                            "original_price",
                            jsonInt(res, "standard_price", 0)
                    );
                    int discount = jsonInt(res, "discount", 0);
                    int total = jsonInt(
                            res,
                            "price",
                            jsonInt(res, "final_price", original)
                    );
                    int balance = jsonInt(res, "balance", 0);

                    double distanceKm = res.optDouble("distance_km", Double.NaN);
                    double durationMinutes = res.optDouble("duration_minutes", Double.NaN);
                    String quoteToken = res.optString("quote_token", "");
                    if (route==null || !CustomerFinancialRules.validRideQuote(original, total) || quoteToken.isEmpty()
                            || !Double.isFinite(distanceKm) || distanceKm < 0
                            || !Double.isFinite(durationMinutes) || durationMinutes < 0) {
                        showShopQuoteRetry(quoteTicket, "Ongkir belum dapat diverifikasi. Coba hitung ulang.");
                        return;
                    }
                    Locale id = new Locale("id", "ID");
                    distanceInfoText.setText(String.format(id, "Rute · %.1f km", distanceKm)+route.suffix());
                    durationInfoText.setText(String.format(id, "± %.0f menit", Math.max(1.0, durationMinutes)));

                    if (!shopFareGate.accept(quoteTicket, quoteKey)) return;
                    acceptedShopQuoteToken = quoteToken;
                    SmartRidePremiumUi.status(premiumFareStatus,true,false);
                    if(!requestedRouteChoice.isEmpty()&&!requestedRouteChoice.equals(route.hash))toastDialog("Rute diperbarui. Periksa ongkir terbaru.");
                    routeChoice.remember(requestedRouteKey,route);
                    quotedRoute = route;
                    if(!isCatalogOrder()&&routeChoice.armLocalRecovery(requestedRouteKey,route))
                        featureRuntime.postDelayed(mainHandler,()->{
                            if(quantumQuoteOwner.matches(this)&&nearbyDriverScreenVisible&&!destroyed&&!ordering&&isShopQuoteCurrent(quoteTicket,quoteKey)
                                &&quotedRoute==route&&routeChoice.beginLocalRecovery(requestedRouteKey,route)){
                                nextShopFullSearch=true;requestPaymentQuote();
                            }
                        },routeChoice.recoveryDelayMs());
                    royaltyOriginalFare=original;
                    int voucherDiscount=jsonInt(res,"voucher_discount",Math.max(0,discount-jsonInt(res,"hemat_discount",0)));
                    shopVoucherLabel(voucherDiscount>0?"Hemat Rp"+formatMoney(voucherDiscount):(voucherInput.getText().toString().trim().isEmpty()?"Voucher":"Voucher dipilih"));
                    if (orderBtn != null) {
                        orderBtn.setText("Pesan " + shoppingName());
                        orderBtn.setEnabled(true);
                    }
                    if(mapView!=null)mapView.endRoutePreparation();
                    drawQuotedRoute();
                    if(isCatalogOrder())finalPriceText.setText("Ongkir Rp "+formatMoney(total));
                    else SmartRidePremiumUi.verifiedPrice(finalPriceText,"Rp "+formatMoney(total));

                    if (discount > 0 && original > total) {
                        originalPriceText.setVisibility(View.VISIBLE);
                        originalPriceText.setText("Rp " + formatMoney(original));
                        originalPriceText.setPaintFlags(
                                originalPriceText.getPaintFlags()
                                        | Paint.STRIKE_THRU_TEXT_FLAG
                        );
                        finalPriceText.setTextColor(Color.parseColor("#16A34A"));
                        discountInfoText.setVisibility(View.VISIBLE);
                        discountInfoText.setText(
                                "Hemat Rp " + formatMoney(discount)
                        );
                    } else {
                        originalPriceText.setVisibility(View.GONE);
                        originalPriceText.setPaintFlags(
                                originalPriceText.getPaintFlags()
                                        & ~Paint.STRIKE_THRU_TEXT_FLAG
                        );
                        finalPriceText.setTextColor(Color.parseColor("#0B3A78"));
                        discountInfoText.setVisibility(View.GONE);
                    }

                    String label = quotePaymentMethod.equals("balance")
                            ? "Transiva Pay"
                            : "Tunai";
                    shopPaymentLabel(quotePaymentMethod.equals("balance"));

                    String info = label;
                    if (quotePaymentMethod.equals("balance")) {
                        info += " • Saldo Rp" + formatMoney(balance);
                    }

                    fareText.setText("Ongkir: Rp" + formatMoney(total));
                    paymentSummaryText.setText(info);
                });
            } catch (Exception error) {
                String message = error instanceof TransivaHttpRepository.ServerResponseException
                        ? error.getMessage() : "Koneksi tarif terputus. Coba hitung ulang.";
                featureRuntime.post(mainHandler, () -> {
                    if (isShopQuoteCurrent(quoteTicket, quoteKey)) showShopQuoteRetry(quoteTicket, message);
                });
            }
        }, () -> featureRuntime.post(mainHandler, () -> {
            if (isShopQuoteCurrent(quoteTicket, quoteKey)) {
                showShopQuoteRetry(quoteTicket, "Layanan tarif sedang sibuk. Coba hitung ulang.");
            }
        }));
    }

    private void showShopQuoteRetry(long ticket, String message) {
        if(mapView!=null)mapView.endRoutePreparation();
        nextShopFullSearch=true;shopFareGate.reject(ticket);
        SmartRidePremiumUi.status(premiumFareStatus,false,false);
        routeChoice.clear();
        paymentSummaryText.setText(firstNonEmpty(message, "Ongkir belum tersedia. Coba hitung ulang."));
        paymentSummaryText.setVisibility(View.VISIBLE);
        finalPriceText.setText("Rp —");
        finalPriceText.setTextColor(Color.parseColor("#0B3A78"));
        orderBtn.setText("Hitung ulang ongkir");
        orderBtn.setEnabled(true);
    }

    private String currentShopQuoteKey() {
        String voucher=voucherInput==null?"":voucherInput.getText().toString().trim().toUpperCase(Locale.US);
        return CustomerFareQuoteGate.key(pickupLat,pickupLng,deliveryLat,deliveryLng,paymentMethod,voucher,String.valueOf(userId))+shopRouteKey();
    }
    private boolean isShopQuoteCurrent(long ticket,String key) {
        return !destroyed && !ordering && shopFareGate.isCurrent(ticket) && key.equals(currentShopQuoteKey());
    }
    private void invalidateShopQuote() {
        shopFareGate.invalidate();
        SmartRidePremiumUi.status(premiumFareStatus,false,false);
        acceptedShopQuoteToken = "";
        quotedRoute = null;
        if (mapView != null) mapView.clearRoute();
        if (paymentSummaryText != null) paymentSummaryText.setVisibility(View.GONE);
        if(finalPriceText!=null)finalPriceText.setText("Rp -");
        if(originalPriceText!=null)originalPriceText.setVisibility(View.GONE);
        if(discountInfoText!=null)discountInfoText.setVisibility(View.GONE);
        if(orderBtn!=null && !ordering)orderBtn.setEnabled(false);
    }

    protected int jsonInt(JSONObject json, String key, int fallback) {
        return CustomerJsonValues.intValue(json, key, fallback);
    }

    protected double jsonDouble(JSONObject json, String key, double fallback) {
        return CustomerJsonValues.doubleValue(json, key, fallback);
    }

    protected String formatMoney(int value) {
        return CustomerCommonFormatters.formatMoneyInt(value);
    }

    protected boolean validCoordinate(double latitude, double longitude) {
        return CustomerGeoMath.valid(latitude, longitude);
    }

    protected JSONObject postJson(String urlText, JSONObject payload) throws Exception {
        return TransivaHttpRepository.postJson(this, urlText, payload, TIMEOUT_MS);
    }

    protected String readStream(InputStream stream) throws Exception {
        return CustomerIo.readUtf8(stream);
    }

    protected void updateModeUI() {
        if (orderBtn != null) {
            boolean routeConfirmed = !selectingShoppingStop && "idle".equals(mode)
                    && validCoord(pickupLat, pickupLng) && validCoord(deliveryLat, deliveryLng);
            orderBtn.setVisibility(routeConfirmed ? View.VISIBLE : View.GONE);
        }
        if (selectingShoppingStop) {
            modeText.setText("Pilih titik singgah");
            mapView.setWaypointSelectionMode(shoppingStops.length() + 1);
            mapView.showCenterPin(true);
        } else if ("idle".equals(mode)) {
            modeText.setText("Rute siap");
            mapView.showOrderAction(false, "");
        } else {
            modeText.setText("delivery".equals(mode) ? "Pilih pengantaran" : "Pilih toko di peta");
            mapView.setSelectionMode(mode);
            mapView.showCenterPin(true);
        }
        if(titipConfirm!=null){
            boolean picking=selectingShoppingStop||!"idle".equals(mode);
            titipConfirm.setVisibility(picking?View.VISIBLE:View.GONE);
            if(titipEstimate!=null)titipEstimate.setVisibility(picking?View.GONE:View.VISIBLE);
            titipConfirm.setText(selectingShoppingStop?"Pilih titik singgah": "delivery".equals(mode)?"Pilih tujuan pengantaran":"Pilih lokasi belanja");
        }
        updateShoppingStopButton();
        if(deliveryChrome!=null)deliveryChrome.onStageChanged();
    }

    private void drawQuotedRoute() {
        if (!mapReady || mapView == null || quotedRoute == null
                || !shopFareGate.hasQuote(currentShopQuoteKey())) return;
        quotedRoute.draw(mapView,shopWaypoints());
    }

    protected boolean validCoord(double lat, double lng) {
        return CustomerGeoMath.valid(lat, lng);
    }
    protected boolean isDriverBusy(JSONObject driver) {
        if (driver == null) return false;
        Object raw = driver.opt("is_busy");
        if (raw == null || raw == JSONObject.NULL) raw = driver.opt("busy");
        if (raw == null || raw == JSONObject.NULL) raw = driver.opt("status");
        String value = String.valueOf(raw == null ? "" : raw).trim().toLowerCase(Locale.US);
        return "1".equals(value) || "true".equals(value) || "busy".equals(value)
                || "sibuk".equals(value) || "on_trip".equals(value)
                || "in_progress".equals(value) || "driver_accepted".equals(value);
    }



    private void resetOrderButton() {
        ordering = false;
        setLoading(false);
        orderBtn.setEnabled(true);
        SmartRidePremiumUi.status(premiumFareStatus,shopFareGate.hasQuote(currentShopQuoteKey()),shopFareGate.isPending(currentShopQuoteKey()));
        orderBtn.setText(shopFareGate.hasQuote(currentShopQuoteKey()) ? "Pesan " + shoppingName() : "Hitung ulang ongkir");
    }
    private void setLoading(boolean b) { if (progressBar != null) progressBar.setVisibility(b ? View.VISIBLE : View.GONE); }
    private int checkSelfPermissionCompat(String p) { return android.os.Build.VERSION.SDK_INT >= 23 ? checkSelfPermission(p) : PackageManager.PERMISSION_GRANTED; }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_LOCATION) return;
        if (checkSelfPermissionCompat(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            goToMyLocation();
        } else {
            toastDialog("Izinkan lokasi presisi untuk memakai GPS, atau pilih titik dengan menggeser peta.");
        }
    }

    private void hideKeyboard() { try { ((InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(googleMapInput.getWindowToken(), 0); } catch (Exception ignored) {} }
    private void toastDialog(String msg) { try { new TransivaAlertDialogBuilder(this).setTitle("Transiva").setMessage(msg).setPositiveButton("OK", null).show(); } catch (Exception ignored) {} }
    private String firstNonEmpty(String... v) {
        return CustomerCommonFormatters.firstBasic(v);
    }

    private Button compactPointButton(String title, String sub, String color) {
        Button b = new Button(this);
        b.setText(title + "\n" + sub);
        b.setAllCaps(false);
        compactShopButton(b);
        b.setSingleLine(false);
        b.setTextSize(11);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(dp(10), 0, dp(8), 0);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Color.parseColor(color));
        b.setBackground(roundStroke("#FFFFFF", "#E2E8F0", dp(14), 1));
        return b;
    }

    private String shortAddress(String value) {
        String v = firstNonEmpty(value, "");
        int limit=isCatalogOrder()?38:100;
        if (v.length() > limit) return v.substring(0, limit) + "...";
        return v;
    }

    private String shortCoord(double lat, double lng) {
        return String.format(Locale.US, "%.5f, %.5f", lat, lng);
    }

    private String cleanError(String value) {
        String v = firstNonEmpty(value, "");
        if (v.length() == 0) return "";
        if (v.length() > 160) v = v.substring(0, 160);
        return v;
    }

    private int getDrawableId(String... names) {
        try {
            for (String name : names) {
                int id = getResources().getIdentifier(name, "drawable", getPackageName());
                if (id > 0) return id;
            }
        } catch (Exception ignored) {}
        return 0;
    }

    private Button rowButton(String value, String color) { Button b = smallButton(value, "#FFFFFF", color, "#E2E8F0"); b.setGravity(Gravity.CENTER_VERTICAL); b.setPadding(dp(12), 0, dp(12), 0); return b; }
    private Button smallButton(String value, String bg, String fg, String stroke) { Button b = new Button(this); b.setText(value); b.setAllCaps(false); b.setTextSize(13); b.setTypeface(Typeface.DEFAULT_BOLD); b.setTextColor(Color.parseColor(fg)); b.setBackground(roundStroke(bg, stroke, dp(16), 1)); return b; }
    private TextView text(String value, int sp, String color, boolean bold) { TextView tv = new TextView(this); tv.setText(value); tv.setIncludeFontPadding(false); tv.setTextSize(sp); tv.setTextColor(Color.parseColor(color)); if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD); return tv; }
    private GradientDrawable round(String color, int radius) { GradientDrawable gd = new GradientDrawable(); gd.setColor(Color.parseColor(color)); gd.setCornerRadius(radius); return gd; }
    private GradientDrawable roundStroke(String color, String stroke, int radius, int width) { GradientDrawable gd = round(color, radius); gd.setStroke(dp(width), Color.parseColor(stroke)); return gd; }
    private int dp(int v) {
        return CustomerUiPrimitives.dp(this, v);
    }

    @Override protected void onStart() {
        super.onStart();
        if (mapView != null) mapView.onStartMap();
    }

    @Override protected void onResume() {
        super.onResume();
        featureRuntime.onResume();
        if (!ordering) RideOrderRecoveryPrompt.show(this, CREATE_ORDER_URL);
        nearbyDriverScreenVisible = true;
        if(quantumWarm!=null)quantumWarm.resume();
        if (mapView != null) mapView.onResumeMap();
        if (mapReady) loadMapPlaces();
        loadOnlineDrivers();
    }

    @Override protected void onPause() {
        nearbyDriverScreenVisible = false;
        if(quantumWarm!=null)quantumWarm.pause();
        if(quantumPresence!=null)quantumPresence.stop();
        mainHandler.removeCallbacks(refreshNearbyDrivers);
        featureRuntime.cancel("shop-nearby-drivers");
        if (mapView != null) mapView.onPauseMap();
        featureRuntime.onPause();
        super.onPause();
    }

    @Override public void onLowMemory() {
        super.onLowMemory();
        if (mapView != null) mapView.onLowMemoryMap();
    }

    @Override protected void onStop() {
        if (mapView != null) mapView.onStopMap();
        super.onStop();
    }

    @Override protected void onDestroy() {
        if(quantumPresence!=null)quantumPresence.close();
        if(quantumWarm!=null)quantumWarm.close();
        closeTitipSearch();titipSearchNetwork.destroy();
        if(deliveryChrome!=null)deliveryChrome.dispose();
        shopFareGate.invalidate();
        featureRuntime.destroy();
        destroyed = true;
        try {
            mainHandler.removeCallbacksAndMessages(null);
            if (mapView != null) {
                mapView.onDestroyMap();
                mapView = null;
            }
        } catch (Exception ignored) {}
        super.onDestroy();
    }

}
