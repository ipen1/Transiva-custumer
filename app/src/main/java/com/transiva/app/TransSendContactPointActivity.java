package com.transiva.app;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.location.Address;
import android.location.Geocoder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.gms.location.CurrentLocationRequest;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.MapView;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.gms.tasks.CancellationTokenSource;

import org.json.JSONObject;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Future;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class TransSendContactPointActivity extends CustomerAdaptiveActivity {
    private static final int LOCATION_PERMISSION=724;
    private static final float ZOOM=17f;
    private static final LatLng DEFAULT_CENTER=new LatLng(-0.9003,119.8779);
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService geocoder=Executors.newSingleThreadExecutor();
    private MapView mapView;
    private TransSendInlinePointSearch inlineSearch;
    private GoogleMap googleMap;
    private LatLng selected, pendingSearchPoint, searchResultPoint;
    private String searchResultAddress="", searchResultTitle="";
    private TextView address, addressArea, pinLabel;
    private Button usePoint, routeUpdate;
    private android.widget.ImageButton locate;
    private final java.util.List<com.google.android.gms.maps.model.Marker> sharedMarkers=new java.util.ArrayList<>();
    private final Runnable routePoll=this::loadRoute;
    private String contactId;
    private JSONObject baseRoute, latestRoute;
    private boolean routeVisible, routeReading, routeClosed, cameraMoving;
    private Future<?> addressRead;
    private Runnable addressDebounce;
    private CancellationTokenSource locationRequest;
    private String kind, resolved="";
    private int selectionVersion;
    private boolean confirming;
    private ImageView selectionPin;
    private View selectionRing;
    private String displayedAddress="";
    private long landingAt;
    private final CustomerLifecycleNetworkScope routeNetwork=new CustomerLifecycleNetworkScope();

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Intent intent=getIntent();
        contactId=intent.getStringExtra("route_contact");
        baseRoute=parse(saved==null?intent.getStringExtra("route_snapshot"):saved.getString("route_base"));
        latestRoute=parse(saved==null?null:saved.getString("route_latest"));
        kind=intent.getStringExtra("point_kind");
        if (!"pickup".equals(kind) && !"delivery".equals(kind) && !"stop".equals(kind)) {
            String title=intent.getStringExtra("title");
            kind=title!=null && title.toLowerCase(Locale.ROOT).contains("antar")?"delivery":"pickup";
        }
        if (saved!=null && saved.containsKey("search_lat")) {
            searchResultPoint=new LatLng(saved.getDouble("search_lat"),saved.getDouble("search_lng"));
            searchResultTitle=saved.getString("search_title","");
            searchResultAddress=saved.getString("search_address","");
            pendingSearchPoint=searchResultPoint;
        }
        buildScreen();
        if (inlineSearch!=null && searchResultPoint!=null) inlineSearch.showSelection(searchResultTitle);
        CustomerWindowPolicy.setBarColorsIfChanged(getWindow(), 0xFF07265E, 0xFF0C1E37);

        Bundle mapState=saved==null?null:saved.getBundle("simpel_map");
        mapView.onCreate(mapState);
        double lat=saved==null?intent.getDoubleExtra("lat",Double.NaN):saved.getDouble("lat",Double.NaN);
        double lng=saved==null?intent.getDoubleExtra("lng",Double.NaN):saved.getDouble("lng",Double.NaN);
        boolean seeded=valid(lat,lng);
        LatLng seed=seeded?new LatLng(lat,lng):DEFAULT_CENTER;
        mapView.getMapAsync(map->{
            if (isFinishing() || isDestroyed()) return;
            googleMap=map;
            TransivaMapLayers.install(mapView,map,intent.getBooleanExtra("tiva_picker",false));
            map.getUiSettings().setMapToolbarEnabled(false);
            map.getUiSettings().setMyLocationButtonEnabled(false);
            map.getUiSettings().setRotateGesturesEnabled(false);
            map.getUiSettings().setTiltGesturesEnabled(false);
            updateSavedMarkers();
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(seed,ZOOM));
            map.setOnCameraMoveStartedListener(reason->{
                if (reason==GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE) {
                    cancelLocation();
                    clearSearchSelection();
                }
                cameraMoving=true;
                invalidateAddress();
                if (!confirming) {
                    showAddress("Menyesuaikan titik…","");
                    liftSelection();
                }
                usePoint.setEnabled(false);
                usePoint.setAlpha(.55f);
            });
            map.setOnCameraIdleListener(()->{
                PremiumMapStyle.cameraIdle(this,map,CustomerAppSettings.isDarkMode(this));
                cameraMoving=false;
                if (!confirming) settleSelection(false);
                updateSelection(map.getCameraPosition().target);
            });
            if (seeded) updateSelection(seed);
            else {
                locate.setEnabled(true);
                showAddress("Geser peta atau ambil lokasi","");
            }
            applySearchPreview();
        });
    }

    private void buildScreen() {
        boolean dark=CustomerAppSettings.isDarkMode(this);
        int surface=dark?0xFF152438:Color.WHITE, ink=dark?0xFFF0F6FF:0xFF10284C;
        int muted=dark?0xFFBDD0E6:0xFF486078;
        LinearLayout page=new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(surface);
        LinearLayout header=new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(8),dp(2),dp(12),dp(2));
        header.setBackgroundColor(surface);
        header.setElevation(dp(2));
        Button back=button("‹",ink);
        back.setTextSize(30);
        back.setBackgroundColor(Color.TRANSPARENT);
        back.setContentDescription("Kembali");
        back.setOnClickListener(v->finish());
        header.addView(back,new LinearLayout.LayoutParams(dp(48),dp(48)));
        String title="Atur "+label(kind).toLowerCase(java.util.Locale.ROOT);
        header.addView(text(title,18,ink,true),new LinearLayout.LayoutParams(0,-2,1));
        page.addView(header);
        boolean simpel = getIntent().getBooleanExtra("tiva_picker",false);
        if (simpel || getIntent().getBooleanExtra("allow_search",false)) {
            String hint="Cari "+("pickup".equals(kind)?"jemput":"stop".equals(kind)?"singgah":"tujuan")+" / link Maps";
            inlineSearch=new TransSendInlinePointSearch(this,routeNetwork,this::searchCenter,hint,null,this::previewSearchPoint);
            LinearLayout.LayoutParams searchSize=new LinearLayout.LayoutParams(-1,-2);
            searchSize.setMargins(dp(12),0,dp(12),dp(4));
            page.addView(inlineSearch.view(),searchSize);
            page.setFocusableInTouchMode(true);
            page.requestFocus();
        }

        FrameLayout viewport=new FrameLayout(this);
        mapView=new MapView(this, PremiumMapStyle.options(this));
        viewport.addView(mapView,new FrameLayout.LayoutParams(-1,-1));
        selectionRing=new View(this);
        GradientDrawable outline=new GradientDrawable();
        outline.setShape(GradientDrawable.OVAL);
        outline.setColor((pinColor(kind)&0x00FFFFFF)|0x35000000);
        outline.setStroke(dp(1),0xDCFFFFFF);
        selectionRing.setBackground(outline);
        selectionRing.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        viewport.addView(selectionRing,new FrameLayout.LayoutParams(dp(44),dp(44),Gravity.CENTER));

        View centerDot=new View(this);
        GradientDrawable center=new GradientDrawable();
        center.setShape(GradientDrawable.OVAL);
        center.setColor((pinColor(kind)&0x00FFFFFF)|0xAB000000);
        center.setStroke(dp(1),Color.WHITE);
        centerDot.setBackground(center);
        centerDot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        viewport.addView(centerDot,new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.CENTER));

        selectionPin=new ImageView(this);
        selectionPin.setImageBitmap(pin(kind));
        selectionPin.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        selectionPin.setTranslationY(-dp(26));
        viewport.addView(selectionPin,new FrameLayout.LayoutParams(dp(46),dp(54),Gravity.CENTER));
        pinLabel=text(label(kind),13,ink,true);
        pinLabel.setPadding(dp(11),dp(5),dp(11),dp(5));
        pinLabel.setBackground(gradient(surface,surface,16));
        pinLabel.setElevation(dp(2));
        pinLabel.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if (b-t!=ob-ot) v.setTranslationY(labelOffset(cameraMoving));
        });
        viewport.addView(pinLabel,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));

        locate=new android.widget.ImageButton(this);
        locate.setImageResource(R.drawable.ic_tiva_map_locate);
        locate.setImageTintList(android.content.res.ColorStateList.valueOf(ink));
        locate.setContentDescription("Ambil lokasi saat ini");
        locate.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x330A71E0),gradient(surface,surface,14),null));
        locate.setElevation(dp(4));
        locate.setEnabled(false);
        locate.setOnClickListener(v->requestLocation());
        FrameLayout.LayoutParams locationParams=new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.BOTTOM|Gravity.END);
        locationParams.setMarginEnd(dp(12));
        locationParams.bottomMargin=dp(14);
        viewport.addView(locate,locationParams);
        page.addView(viewport,new LinearLayout.LayoutParams(-1,0,1));

        LinearLayout sheet=new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(14),dp(10),dp(14),dp(8));
        sheet.setBackground(gradient(surface,surface,20));
        sheet.setElevation(dp(4));
        LinearLayout addressRow=new LinearLayout(this);
        addressRow.setGravity(Gravity.CENTER_VERTICAL);
        addressRow.setMinimumHeight(dp(49));
        ImageView pointIcon=new ImageView(this);
        pointIcon.setImageBitmap(pin(kind));
        pointIcon.setPadding(dp(9),dp(8),dp(9),dp(8));
        pointIcon.setBackground(gradient((pinColor(kind)&0x00FFFFFF)|(dark?0x55000000:0x20000000),
                (pinColor(kind)&0x00FFFFFF)|(dark?0x55000000:0x20000000),12));
        pointIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        addressRow.addView(pointIcon,new LinearLayout.LayoutParams(dp(43),dp(43)));
        LinearLayout labels=new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setPadding(dp(10),0,0,0);
        address=text("Menyiapkan peta…",16,ink,true);
        address.setMaxLines(1);
        address.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(address);
        addressArea=text(label(kind),12,muted,false);
        addressArea.setMaxLines(2);
        addressArea.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(addressArea);
        addressRow.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        addressRow.setOnClickListener(v->{
            if (displayedAddress.isEmpty()) return;
            TextView full=text(displayedAddress,15,ink,false);
            full.setTextIsSelectable(true);
            full.setPadding(dp(20),dp(9),dp(20),dp(9));
            android.widget.ScrollView content=new android.widget.ScrollView(this);
            content.addView(full);
            new TransivaAlertDialogBuilder(this).setTitle(label(kind)).setView(content)
                    .setPositiveButton("Tutup",null).show();
        });
        sheet.addView(addressRow,new LinearLayout.LayoutParams(-1,-2));
        routeUpdate=button("Rute diperbarui · Tinjau",0xFF124480);
        routeUpdate.setBackground(gradient(0xFFE0F0FF,0xFFF0F7FF,12));
        routeUpdate.setOnClickListener(v->reviewRoute());
        routeUpdate.setVisibility(latestRoute==null?View.GONE:View.VISIBLE);
        sheet.addView(routeUpdate);
        usePoint=button("Pakai "+label(kind).toLowerCase(java.util.Locale.ROOT),Color.WHITE);
        if (simpel) TivaPointStyle.forKind(kind).apply(this,usePoint);
        else usePoint.setBackground(gradient(0xFF0735B7,0xFF0879EB,13));
        usePoint.setEnabled(false);
        usePoint.setAlpha(.55f);
        usePoint.setOnClickListener(v->confirm());
        LinearLayout.LayoutParams confirmLayout=new LinearLayout.LayoutParams(-1,-2);
        confirmLayout.topMargin=dp(8);
        sheet.addView(usePoint,confirmLayout);
        page.addView(sheet);
        setContentView(page);
    }

    private static JSONObject parse(String raw) {
        try { return raw==null?null:new JSONObject(raw); }
        catch (org.json.JSONException ignored) { return null; }
    }

    private void updateSavedMarkers() {
        if (googleMap==null) return;
        for (com.google.android.gms.maps.model.Marker marker:sharedMarkers) marker.remove();
        sharedMarkers.clear();
        for (String type:new String[]{"pickup","delivery","stop"}) {
            if (type.equals(kind)) continue;
            JSONObject point=baseRoute==null?parse(getIntent().getStringExtra("saved_"+type)):baseRoute.optJSONObject(type);
            addSavedMarker(type,label(type),point);
        }
        try {
            org.json.JSONArray stops=baseRoute==null
                    ? new org.json.JSONArray(getIntent().getStringExtra("saved_stops")==null
                        ? "[]" : getIntent().getStringExtra("saved_stops"))
                    : baseRoute.optJSONArray("stops");
            int editing=getIntent().getIntExtra("editing_stop","stop".equals(kind)?0:-1);
            for (int i=0;stops!=null && i<stops.length();i++) {
                if (i==editing || (i==0 && baseRoute!=null && !"stop".equals(kind))) continue;
                addSavedMarker("stop","Singgah "+(i+1),stops.optJSONObject(i));
            }
        } catch (org.json.JSONException ignored) { }
    }

    private void addSavedMarker(String type,String title,JSONObject point) {
        if (point==null) return;
        double lat=point.optDouble("lat"),lng=point.optDouble("lng");
        if (!valid(lat,lng)) return;
        Bitmap image=Bitmap.createScaledBitmap(pin(type),dp(28),dp(32),true);
        com.google.android.gms.maps.model.Marker marker=googleMap.addMarker(new MarkerOptions()
                .position(new LatLng(lat,lng)).anchor(.5f,1f).title(title)
                .snippet(point.optString("address")).icon(BitmapDescriptorFactory.fromBitmap(image)));
        if (marker!=null) sharedMarkers.add(marker);
    }

    private void loadRoute() {
        if (!routeVisible || routeReading || routeClosed || confirming || baseRoute==null || contactId==null) return;
        routeReading=true;
        routeNetwork.execute(()->{
            JSONObject reply=null;
            try {
                reply=TransivaHttpRepository.postJson(this,ApiConfig.server("trans_simpel.php"),
                        new JSONObject().put("action","get").put("contact_id",contactId),8000);
            } catch (Exception ignored) { }
            JSONObject result=reply;
            routeNetwork.post(main,()->routeLoaded(result));
        },()->routeNetwork.post(main,()->routeLoaded(null)));
    }

    private void routeLoaded(JSONObject reply) {
        routeReading=false;
        if (!routeVisible || isFinishing() || isDestroyed() || confirming) return;
        JSONObject snapshot=reply==null?null:reply.optJSONObject("route");
        if (snapshot!=null && reply.optBoolean("success")) {
            if (!"accepted".equals(snapshot.optString("state"))) {
                routeClosed=true;
                routeUpdate.setVisibility(View.VISIBLE);
                routeUpdate.setText("Rute tidak dapat diubah");
                routeUpdate.setEnabled(false);
                updateConfirmButton();
                return;
            }
            if (snapshot.optInt("revision")>baseRoute.optInt("revision")
                    && (latestRoute==null || snapshot.optInt("revision")>=latestRoute.optInt("revision"))) {
                latestRoute=snapshot;
                routeUpdate.setVisibility(View.VISIBLE);
                updateConfirmButton();
            }
        }
        main.postDelayed(routePoll,4500L);
    }

    private LatLng searchCenter() {
        if (googleMap!=null) return googleMap.getCameraPosition().target;
        double lat=getIntent().getDoubleExtra("lat",Double.NaN);
        double lng=getIntent().getDoubleExtra("lng",Double.NaN);
        return valid(lat,lng)?new LatLng(lat,lng):DEFAULT_CENTER;
    }

    private void previewSearchPoint(double lat,double lng,String matchedTitle,String matchedAddress) {
        if (confirming || isFinishing() || isDestroyed() || !valid(lat,lng)) return;
        searchResultTitle=matchedTitle==null?"":matchedTitle.trim();
        inlineSearch.showSelection(searchResultTitle);
        cancelLocation();
        pendingSearchPoint=new LatLng(lat,lng);
        searchResultPoint=pendingSearchPoint;
        searchResultAddress=matchedAddress==null?"":matchedAddress.trim();
        applySearchPreview();
    }

    private void applySearchPreview() {
        if (googleMap==null || pendingSearchPoint==null) return;
        LatLng point=pendingSearchPoint;
        pendingSearchPoint=null;
        googleMap.moveCamera(CameraUpdateFactory.newLatLngZoom(point,ZOOM));
        if (!cameraMoving) updateSelection(point);
    }

    private boolean pointChanged() {
        if (latestRoute==null || baseRoute==null) return false;
        JSONObject oldPoint=baseRoute.optJSONObject(kind), newPoint=latestRoute.optJSONObject(kind);
        if (oldPoint==null || newPoint==null) return oldPoint!=newPoint;
        return oldPoint.optDouble("lat")!=newPoint.optDouble("lat")
                || oldPoint.optDouble("lng")!=newPoint.optDouble("lng")
                || !oldPoint.optString("address").equals(newPoint.optString("address"));
    }

    private void reviewRoute() {
        if (latestRoute==null || routeClosed || confirming) return;
        new TransivaAlertDialogBuilder(this).setTitle("Rute diperbarui")
                .setMessage(pointChanged()?"Titik ini diubah dari perangkat lain. Pilih titik terbaru atau pertahankan pratinjau Anda."
                        :"Titik lain di rute telah berubah. Pratinjau Anda tetap tersedia.")
                .setNegativeButton("Pertahankan pratinjau",(dialog,which)->adoptRoute(false))
                .setPositiveButton("Muat titik terbaru",(dialog,which)->adoptRoute(true)).show();
    }

    private void adoptRoute(boolean center) {
        if (latestRoute==null || routeClosed || confirming) return;
        if (center) clearSearchSelection();
        baseRoute=latestRoute;
        latestRoute=null;
        routeUpdate.setVisibility(View.GONE);
        updateSavedMarkers();
        JSONObject point=baseRoute.optJSONObject(kind);
        if (center && googleMap!=null && point!=null && valid(point.optDouble("lat"),point.optDouble("lng"))) {
            LatLng target=new LatLng(point.optDouble("lat"),point.optDouble("lng"));
            googleMap.moveCamera(CameraUpdateFactory.newLatLngZoom(target,ZOOM));
            if (!cameraMoving) updateSelection(target);
        }
        updateConfirmButton();
    }

    private void updateConfirmButton() {
        boolean enabled=selected!=null && !cameraMoving && !confirming && !routeClosed && !pointChanged();
        usePoint.setEnabled(enabled);
        usePoint.setAlpha(enabled?1f:.55f);
    }

    private void invalidateAddress() {
        selectionVersion++;
        if (addressDebounce!=null) main.removeCallbacks(addressDebounce);
        if (addressRead!=null) addressRead.cancel(true);
    }

    private void updateSelection(LatLng point) {
        if (confirming || !valid(point.latitude,point.longitude)) return;
        invalidateAddress();
        selected=point;
        boolean matched=searchResultPoint!=null
                && Math.abs(searchResultPoint.latitude-point.latitude)<=0.00002
                && Math.abs(searchResultPoint.longitude-point.longitude)<=0.00002;
        if (matched) selected=searchResultPoint;
        resolved=matched?searchResultAddress:"";
        if (resolved.isEmpty()) showAddress(coordinates(point),label(kind));
        else if (matched) renderSearchAddress(resolved);
        else renderResolvedAddress(resolved);
        updateConfirmButton();
        locate.setEnabled(locationRequest==null);
        if (!resolved.isEmpty()) return;
        int version=selectionVersion;
        addressDebounce=()->addressRead=geocoder.submit(()->{
            String found="";
            try {
                List<Address> matches=new Geocoder(this,new Locale("id","ID"))
                        .getFromLocation(point.latitude,point.longitude,1);
                if (matches!=null && !matches.isEmpty()) found=matches.get(0).getAddressLine(0);
            } catch (Exception ignored) {}
            String ready=found==null?"":found.trim();
            main.post(()->{
                if (version!=selectionVersion || isFinishing() || isDestroyed()) return;
                resolved=ready;
                if (!resolved.isEmpty()) {
                    if (matched) renderSearchAddress(resolved); else renderResolvedAddress(resolved);
                }
                if (confirming) finishPoint(point,resolved.isEmpty()?coordinates(point):resolved);
            });
        });
        main.postDelayed(addressDebounce,350L);
    }

    private void showAddress(String headline,String subline) {
        address.setText(headline);
        addressArea.setText(subline);
        addressArea.setVisibility(subline.isEmpty()?View.GONE:View.VISIBLE);
        displayedAddress=subline.isEmpty()?"":headline;
    }

    private void clearSearchSelection() {
        if (searchResultPoint!=null && inlineSearch!=null) inlineSearch.showSelection("");
        searchResultPoint=null;
        pendingSearchPoint=null;
    }

    private void renderSearchAddress(String full) {
        if (searchResultTitle.isEmpty()) { renderResolvedAddress(full); return; }
        showAddress(searchResultTitle,full.equals(searchResultTitle)?label(kind):full);
        displayedAddress=full;
    }

    private void renderResolvedAddress(String full) {
        String[] lines=full.split(",\\s*",3);
        if (lines.length>=3) {
            String[] area=lines[2].split(",\\s*",3);
            showAddress(lines[0]+" · "+lines[1],area.length>1?area[0]+", "+area[1]:area[0]);
        } else if (lines.length==2) showAddress(lines[0],lines[1]);
        else showAddress(full,label(kind));
        displayedAddress=full;
    }

    private boolean motionEnabled() {
        return android.os.Build.VERSION.SDK_INT<26 || android.animation.ValueAnimator.areAnimatorsEnabled();
    }

    private float labelOffset(boolean lifted) {
        return -dp(lifted?66:57)-pinLabel.getHeight()/2f;
    }

    private void liftSelection() {
        if (!motionEnabled()) return;
        selectionPin.animate().cancel();
        pinLabel.animate().cancel();
        selectionRing.animate().cancel();
        selectionPin.animate().translationY(-dp(35)).setDuration(145).start();
        pinLabel.animate().translationY(labelOffset(true)).setDuration(145).start();
        selectionRing.animate().scaleX(.76f).scaleY(.76f).alpha(.55f).setDuration(145).start();
    }

    private void settleSelection(boolean confirmed) {
        if (!motionEnabled()) {
            selectionPin.setTranslationY(-dp(26));
            pinLabel.setTranslationY(labelOffset(false));
            selectionRing.setScaleX(1f);
            selectionRing.setScaleY(1f);
            selectionRing.setAlpha(1f);
            return;
        }
        selectionPin.animate().cancel();
        pinLabel.animate().cancel();
        selectionRing.animate().cancel();
        long duration=confirmed?220:185;
        if (confirmed) landingAt=android.os.SystemClock.uptimeMillis()+duration;
        if (confirmed) selectionPin.setTranslationY(-dp(30));
        selectionPin.animate().translationY(-dp(26)).setDuration(duration)
                .setInterpolator(new android.view.animation.OvershootInterpolator(.85f)).start();
        pinLabel.animate().translationY(labelOffset(false)).setDuration(duration)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        selectionRing.setScaleX(confirmed?.72f:.84f);
        selectionRing.setScaleY(confirmed?.72f:.84f);
        selectionRing.setAlpha(.95f);
        selectionRing.animate().scaleX(confirmed?1.34f:1.05f).scaleY(confirmed?1.34f:1.05f)
                .alpha(confirmed?.24f:.72f).setDuration(duration).start();
    }

    private void confirm() {
        if (confirming || selected==null || !usePoint.isEnabled()) return;
        cancelLocation();
        confirming=true;
        LatLng point=selected;
        googleMap.getUiSettings().setAllGesturesEnabled(false);
        usePoint.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        settleSelection(true);
        if (!resolved.isEmpty()) {
            finishPoint(point,resolved);
            return;
        }
        usePoint.setEnabled(false);
        locate.setEnabled(false);
        usePoint.setText("Menentukan alamat…");
        main.postDelayed(()->finishPoint(point,coordinates(point)),2500L);
    }

    private void finishPoint(LatLng point,String resultAddress) {
        if (isFinishing() || isDestroyed()) return;
        long delay=landingAt-android.os.SystemClock.uptimeMillis();
        if (delay>0) {
            main.postDelayed(()->finishPoint(point,resultAddress),delay);
            return;
        }
        Intent result=new Intent().putExtra("lat",point.latitude).putExtra("lng",point.longitude)
                .putExtra("address",resultAddress);
        if (baseRoute!=null) {
            JSONObject previous=baseRoute.optJSONObject(kind);
            result.putExtra("route_revision",baseRoute.optInt("revision"))
                    .putExtra("route_previous",previous==null?"":previous.toString());
        }
        setResult(RESULT_OK,result);
        finish();
    }

    private void requestLocation() {
        if (googleMap==null || confirming || locationRequest!=null) return;
        boolean fine=checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;
        if (!fine && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION},LOCATION_PERMISSION);
            return;
        }
        CancellationTokenSource request=new CancellationTokenSource();
        locationRequest=request;
        locate.setEnabled(false);
        CurrentLocationRequest query=new CurrentLocationRequest.Builder()
                .setPriority(fine?Priority.PRIORITY_HIGH_ACCURACY:Priority.PRIORITY_BALANCED_POWER_ACCURACY)
                .setDurationMillis(8000).setMaxUpdateAgeMillis(8000).build();
        try {
            LocationServices.getFusedLocationProviderClient(this).getCurrentLocation(query,request.getToken())
                    .addOnCompleteListener(task->{
                        if (request!=locationRequest || isFinishing() || isDestroyed()) return;
                        cancelLocation();
                        android.location.Location location=task.isSuccessful()?task.getResult():null;
                        if (location!=null && valid(location.getLatitude(),location.getLongitude())) {
                            clearSearchSelection();
                            googleMap.moveCamera(CameraUpdateFactory.newLatLngZoom(
                                    new LatLng(location.getLatitude(),location.getLongitude()),ZOOM));
                            updateSelection(googleMap.getCameraPosition().target);
                        } else showLocationError();
                    });
        } catch (SecurityException error) { cancelLocation(); showLocationError(); }
    }

    private void showLocationError() {
        Toast.makeText(this,"Lokasi belum ditemukan. Geser peta untuk memilih titik.",Toast.LENGTH_SHORT).show();
    }

    private void cancelLocation() {
        CancellationTokenSource previous=locationRequest;
        locationRequest=null;
        if (previous!=null) previous.cancel();
        if (locate!=null) locate.setEnabled(googleMap!=null && !confirming);
    }

    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(request,permissions,results);
        if (request==LOCATION_PERMISSION && results.length>0 && results[0]==PackageManager.PERMISSION_GRANTED) requestLocation();
    }

    private static String coordinates(LatLng p) {
        return String.format(Locale.US,"%.6f, %.6f",p.latitude,p.longitude);
    }

    private static boolean valid(double lat,double lng) {
        return Math.abs(lat)<=90 && Math.abs(lng)<=180 && lat!=0 && lng!=0;
    }

    private static String label(String type) {
        return "delivery".equals(type)?"Titik antar":"stop".equals(type)?"Titik singgah":"Titik jemput";
    }

    private int pinColor(String type) {
        if (getIntent().getBooleanExtra("tiva_picker",false)) return TivaPointStyle.forKind(type).accent;
        return "delivery".equals(type)?0xFFDB464C:"stop".equals(type)?0xFF145CCD:0xFF08785B;
    }

    private Bitmap pin(String type) {
        Bitmap bitmap=Bitmap.createBitmap(dp(40),dp(46),Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(bitmap);
        canvas.scale(bitmap.getWidth()/40f,bitmap.getHeight()/46f);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(pinColor(type));
        Path shape=new Path();
        shape.moveTo(20,44);
        shape.cubicTo(15,38,2,29,2,19);
        shape.cubicTo(2,-4,38,-4,38,19);
        shape.cubicTo(38,29,25,38,20,44);
        shape.close();
        canvas.drawPath(shape,paint);
        paint.setColor(Color.WHITE);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f);
        canvas.drawPath(shape,paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        if ("delivery".equals(type)) {
            canvas.drawRect(12,10,14,28,paint);
            for (int row=0;row<3;row++) {
                for (int col=0;col<3;col++) {
                    if ((row+col)%2==0) canvas.drawRect(15+4*col,11+4*row,19+4*col,15+4*row,paint);
                }
            }
        } else if ("stop".equals(type)) {
            canvas.drawRoundRect(15,12,25,25,2,2,paint);
        } else {
            canvas.drawCircle(20,13,4,paint);
            canvas.drawRoundRect(13,19,27,27,4,4,paint);
        }
        return bitmap;
    }

    private Button button(String title,int color) {
        Button button=new Button(this);
        button.setAllCaps(false);
        button.setText(title);
        button.setTextColor(color);
        button.setTextSize(15);
        button.setMinHeight(dp(48));
        return button;
    }

    private TextView text(String title,int size,int color,boolean bold) {
        TextView view=new TextView(this);
        view.setText(title);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(null,android.graphics.Typeface.BOLD);
        return view;
    }

    private GradientDrawable gradient(int start,int end,int radius) {
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{start,end});
        bg.setCornerRadius(dp(radius));
        return bg;
    }

    private int dp(int value) { return Math.round(getResources().getDisplayMetrics().density*value); }

    @Override protected void onStart() { super.onStart(); mapView.onStart(); }
    @Override protected void onResume() { super.onResume(); mapView.onResume(); routeVisible=true; loadRoute(); }
    @Override protected void onPause() {
        routeVisible=false;
        main.removeCallbacks(routePoll);
        cancelLocation();
        mapView.onPause();
        super.onPause();
    }
    @Override protected void onStop() { mapView.onStop(); super.onStop(); }
    @Override public void onLowMemory() { super.onLowMemory(); mapView.onLowMemory(); }
    @Override protected void onDestroy() {
        if (inlineSearch!=null) inlineSearch.close();
        invalidateAddress();
        main.removeCallbacksAndMessages(null);
        geocoder.shutdownNow();
        routeNetwork.destroy();
        PremiumBuildingTiles.forget(googleMap);
        mapView.onDestroy();
        super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        Bundle map=new Bundle();
        mapView.onSaveInstanceState(map);
        out.putBundle("simpel_map",map);
        if (searchResultPoint!=null) {
            out.putDouble("search_lat",searchResultPoint.latitude);
            out.putDouble("search_lng",searchResultPoint.longitude);
            out.putString("search_title",searchResultTitle);
            out.putString("search_address",searchResultAddress);
        }
        if (baseRoute!=null) out.putString("route_base",baseRoute.toString());
        if (latestRoute!=null) out.putString("route_latest",latestRoute.toString());
        if (googleMap!=null) {
            LatLng point=googleMap.getCameraPosition().target;
            if (selected!=null) {
                out.putDouble("lat",point.latitude);
                out.putDouble("lng",point.longitude);
            }
        }
    }
}
