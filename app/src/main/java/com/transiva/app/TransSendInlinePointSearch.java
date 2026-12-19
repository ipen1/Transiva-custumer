package com.transiva.app;

import android.app.Activity;
import android.content.Context;
import android.content.ClipboardManager;
import android.content.ClipData;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.location.Address;
import android.location.Geocoder;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.gms.maps.model.LatLng;
import com.google.android.libraries.places.api.Places;
import com.google.android.libraries.places.api.model.AutocompleteSessionToken;
import com.google.android.libraries.places.api.model.Place;
import com.google.android.libraries.places.api.net.FetchPlaceRequest;
import com.google.android.libraries.places.api.net.PlacesClient;

import org.json.JSONObject;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Inline address search. The chosen result moves the existing map before confirmation. */
final class TransSendInlinePointSearch {
    interface Selection { void picked(double lat,double lng,String address); }
    interface PlaceSelection { void picked(double lat,double lng,String title,String address); }
    interface MapCenter { LatLng get(); }

    private final Activity host;
    private final CustomerLifecycleNetworkScope network;
    private final PlaceSelection selection;
    private final boolean dark;
    private boolean settingSelection;
    private final MapCenter mapCenter;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final LinearLayout panel, results;
    private final ScrollView scroll;
    private final EditText input;
    private PlacesClient places;
    private TransportPlaceSearch placesSearch;
    private final AutocompleteSessionToken token=AutocompleteSessionToken.newInstance();
    private boolean closed;
    private int request;

    TransSendInlinePointSearch(Activity host,CustomerLifecycleNetworkScope network,LatLng center,
                              String hint,Runnable closePanel,Selection selection) {
        this(host, network, () -> center, hint, closePanel, (lat,lng,title,address) -> selection.picked(lat,lng,address));
    }

    TransSendInlinePointSearch(Activity host, CustomerLifecycleNetworkScope network,
                              MapCenter mapCenter,
                              String hint, Runnable closePanel, PlaceSelection selection) {
        this.host=host;this.network=network;this.mapCenter=mapCenter;this.selection=selection;
        panel=new LinearLayout(host);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(0,dp(4),0,dp(4));
        LinearLayout row=new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        input=new EditText(host);
        input.setSingleLine();
        input.setTextSize(13);
        input.setHint(hint);
        input.setContentDescription(hint);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        input.setPaddingRelative(dp(10),0,dp(6),0);
        dark=CustomerAppSettings.isDarkMode(host);
        int ink=dark?0xffeff7ff:0xff0b3a78;
        GradientDrawable searchSurface=new GradientDrawable();
        searchSurface.setColor(dark?0xff18283d:0xfff7fbff);
        searchSurface.setCornerRadius(dp(12));
        searchSurface.setStroke(dp(1),dark?0xff45617d:0xffccdff5);
        boolean persistent=closePanel==null;
        if (persistent) {
            row.setBackground(searchSurface);
            input.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            input.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_smart_search,0,0,0);
            input.setCompoundDrawableTintList(ColorStateList.valueOf(dark?0xff9bc9ff:0xff1e62b7));
            input.setCompoundDrawablePadding(dp(7));
            row.setPaddingRelative(0,0,dp(4),0);
        } else {
            row.setBackground(searchSurface);
            input.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            android.graphics.drawable.Drawable icon=host.getDrawable(R.drawable.ic_smart_search);
            if(icon!=null)icon.setBounds(0,0,dp(15),dp(15));
            input.setCompoundDrawablesRelative(icon,null,null,null);
            input.setCompoundDrawablePadding(dp(6));
            row.setPaddingRelative(0,0,dp(4),0);
        }
        input.setTextColor(ink);
        input.setHintTextColor(dark?0xffaabbd0:0xff66758a);
        row.addView(input,new LinearLayout.LayoutParams(0,dp(persistent?44:40),1));
        Button action=new Button(host);
        action.setAllCaps(false);
        action.setText(persistent?"Tempel":"Peta");
        if (persistent) {
            action.setContentDescription("Tempel alamat atau link Maps");
            action.setTextColor(dark?0xffb9dcff:0xff0954ad);
            action.setTextSize(12);
            action.setMinWidth(0);
            action.setMinimumWidth(0);
            action.setMinimumHeight(0);
            action.setMinHeight(0);
            action.setPaddingRelative(dp(8),0,dp(8),0);
            GradientDrawable fill=new GradientDrawable();
            fill.setCornerRadius(dp(9));
            fill.setColor(dark?0xff244260:0xffe7f1ff);
            action.setBackground(new RippleDrawable(ColorStateList.valueOf(0x300876e3),fill,null));
        }
        if(!persistent){
            DeliveryMapChrome.compact(action,dp(36),12);
            action.setTextColor(dark?0xffb9dcff:0xff0954ad);
            action.setContentDescription("Tutup pencarian dan pilih lokasi pada peta");
            action.setPadding(dp(12),0,dp(12),0);
            GradientDrawable pill=new GradientDrawable();
            pill.setCornerRadius(dp(9));pill.setColor(dark?0xff244260:0xffe7f1ff);
            action.setBackground(new RippleDrawable(ColorStateList.valueOf(0x300876e3),pill,null));
        }
        action.setOnClickListener(v->{if(persistent)paste();else closePanel.run();});
        row.addView(action,new LinearLayout.LayoutParams(-2,dp(persistent?38:36)));
        panel.addView(row);
        scroll=new ScrollView(host) {
            @Override protected void onMeasure(int widthSpec,int heightSpec) {
                int limit=Math.min(dp(174),host.getResources().getDisplayMetrics().heightPixels/4);
                if (MeasureSpec.getMode(heightSpec)!=MeasureSpec.UNSPECIFIED) {
                    limit=Math.min(limit,MeasureSpec.getSize(heightSpec));
                }
                super.onMeasure(widthSpec,MeasureSpec.makeMeasureSpec(limit,MeasureSpec.AT_MOST));
            }
        };
        results=new LinearLayout(host);
        results.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(results);
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,-2));
        scroll.setVisibility(View.GONE);
        try {
            if (!Places.isInitialized()) {
                String key=host.getString(R.string.google_maps_key).trim();
                if (!key.isEmpty()) Places.initializeWithNewPlacesApiEnabled(host.getApplicationContext(),key);
            }
            if (Places.isInitialized()) {
                places=Places.createClient(host);
                placesSearch=new TransportPlaceSearch(places);
            }
        } catch (RuntimeException ignored) { }
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) {}
            public void afterTextChanged(Editable s) { if(!settingSelection) schedule(s.toString().trim(),300); }
        });
        input.setOnEditorActionListener((v,id,event)->{
            if(id!=EditorInfo.IME_ACTION_SEARCH)return false;
            schedule(input.getText().toString().trim(),0);
            hideKeyboard();
            return true;
        });
    }

    View view(){return panel;}

    void focusForMap() {
        input.post(()->{
            if(closed||!input.isShown())return;
            input.requestFocus();
            InputMethodManager keyboard=(InputMethodManager)host.getSystemService(Context.INPUT_METHOD_SERVICE);
            if(keyboard!=null)keyboard.showSoftInput(input,InputMethodManager.SHOW_IMPLICIT);
        });
    }

    void close() {
        closed=true;
        request++;
        main.removeCallbacksAndMessages(null);
        if(placesSearch!=null)placesSearch.cancel();
        if(input.hasFocus())hideKeyboard();
    }

    void showSelection(String title) {
        request++;
        main.removeCallbacksAndMessages(null);
        if(placesSearch!=null)placesSearch.cancel();
        results.removeAllViews();
        scroll.setVisibility(View.GONE);
        settingSelection=true;
        try {
            input.setText(title);
            input.setSelection(input.length());
        } finally { settingSelection=false; }
        if(!title.isEmpty()) hideKeyboard();
    }

    private void paste() {
        ClipboardManager clipboard=(ClipboardManager)host.getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clip=clipboard==null?null:clipboard.getPrimaryClip();
        CharSequence value=clip==null||clip.getItemCount()==0?null:clip.getItemAt(0).coerceToText(host);
        if (value==null || value.toString().trim().isEmpty()) {
            android.widget.Toast.makeText(host,"Belum ada alamat atau link yang disalin.",android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        String query=value.toString().trim();
        input.setText(query);
        input.setSelection(input.length());
        schedule(query,0);
        hideKeyboard();
    }

    private void hideKeyboard() {
        InputMethodManager keyboard=(InputMethodManager)host.getSystemService(Context.INPUT_METHOD_SERVICE);
        if(keyboard!=null)keyboard.hideSoftInputFromWindow(input.getWindowToken(),0);
        input.clearFocus();
    }

    private void schedule(String query,long delay) {
        int ticket=++request;
        main.removeCallbacksAndMessages(null);
        if(placesSearch!=null)placesSearch.cancel();
        results.removeAllViews();
        scroll.setVisibility(query.length()>=3?View.VISIBLE:View.GONE);
        if(query.length()>=3) main.postDelayed(()->search(query,ticket),delay);
    }

    private boolean current(int ticket) {
        return !closed && ticket==request && !host.isFinishing() && !host.isDestroyed();
    }

    private void search(String query,int ticket) {
        if(!current(ticket)) return;
        LatLng center=mapCenter.get();
        showStatus("Mencari lokasi…");
        String link=TransportMapsInput.findLink(query);
        double[] coordinate=TransportMapsInput.coordinates(link.isEmpty()?query:link);
        if (coordinate!=null && TransportSearchRanking.valid(coordinate[0],coordinate[1])) {
            selection.picked(coordinate[0],coordinate[1],link.isEmpty()?query:"Titik dari Google Maps","");
            return;
        }
        if(!link.isEmpty()||placesSearch==null){
            searchFallback(query,link,center,ticket);
            return;
        }
        placesSearch.search(query,center.latitude,center.longitude,token,new TransportPlaceSearch.Callback(){
            public void onResults(List<TransportSearchRanking.Result> matches,boolean wider,boolean complete){
                if(!current(ticket))return;
                if(matches.isEmpty()){if(complete)searchFallback(query,"",center,ticket);return;}
                results.removeAllViews();
                for(TransportSearchRanking.Result match:matches) addResult(match.name,match.address,()->pickResult(match,ticket));
            }
            public void onFailure(){ if(current(ticket))searchFallback(query,"",center,ticket); }
        });
    }

    private void pickResult(TransportSearchRanking.Result match,int ticket) {
        if(!current(ticket))return;
        if(match.hasCoordinates()) {
            selection.picked(match.latitude,match.longitude,match.name,address(match.name,match.address));
            return;
        }
        final int pick=++request;
        placesSearch.cancel();
        showStatus("Menyiapkan titik…");
        FetchPlaceRequest ask=FetchPlaceRequest.builder(match.id,Arrays.asList(Place.Field.LOCATION,Place.Field.FORMATTED_ADDRESS))
                .setSessionToken(token).build();
        places.fetchPlace(ask).addOnSuccessListener(response->{
            if(!current(pick))return;
            LatLng point=response.getPlace().getLocation();
            if(point==null)showStatus("Lokasi belum ditemukan. Geser peta atau cari lagi.");
            else selection.picked(point.latitude,point.longitude,match.name,
                    address(address(match.name,response.getPlace().getFormattedAddress()),match.address));
        }).addOnFailureListener(error->{if(current(pick))showStatus("Lokasi belum ditemukan. Geser peta atau cari lagi.");});
    }

    private void searchFallback(String query,String link,LatLng center,int ticket) {
        network.execute(()->{
            double[] coordinates=null;
            String label="";
            String displayTitle=query;
            try {
                if(!link.isEmpty()) {
                    JSONObject response=TransivaHttpRepository.postJson(host,ApiConfig.server("resolve_google_maps.php"),
                            new JSONObject().put("url",link),10000);
                    coordinates=TransportMapsInput.coordinates(response.optString("url",link));
                } else {
                    List<Address> found=new Geocoder(host,new Locale("id","ID")).getFromLocationName(query,5,
                            Math.max(-90,center.latitude-.5),Math.max(-180,center.longitude-.5),
                            Math.min(90,center.latitude+.5),Math.min(180,center.longitude+.5));
                    if(found!=null && !found.isEmpty()) {
                        Address first=found.get(0);
                        coordinates=new double[]{first.getLatitude(),first.getLongitude()};
                        displayTitle=address(query,first.getFeatureName());
                        label=address(displayTitle,first.getAddressLine(0));
                    }
                }
            } catch(Exception ignored) { }
            final double[] point=coordinates;
            final String name=label;
            final String title=displayTitle;
            network.post(main,()->{
                if(!current(ticket))return;
                if(point==null || !TransportSearchRanking.valid(point[0],point[1])) {
                    showStatus("Lokasi belum ditemukan. Geser peta atau cari lagi.");
                } else if(!link.isEmpty()) selection.picked(point[0],point[1],"Titik dari Google Maps","");
                else {
                    results.removeAllViews();
                    addResult(title,name,()->selection.picked(point[0],point[1],title,name));
                }
            });
        },()->main.post(()->{if(current(ticket))showStatus("Pencarian sedang sibuk. Coba lagi.");}));
    }

    private void showStatus(String message) {
        results.removeAllViews();
        TextView status=new TextView(host);
        status.setText(message);
        status.setPadding(dp(8),dp(8),dp(8),dp(8));
        results.addView(status);
    }

    private void addResult(String title,String subtitle,Runnable action) {
        LinearLayout row=new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(54));
        row.setPaddingRelative(dp(8),dp(6),dp(9),dp(6));
        GradientDrawable surface=new GradientDrawable();
        surface.setColor(dark?0xff192c43:0xfff7fbff);
        surface.setCornerRadius(dp(12));
        surface.setStroke(dp(1),dark?0xff344c67:0xffd6e6f8);
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x280d70df),surface,null));
        android.widget.ImageView icon=new android.widget.ImageView(host);
        icon.setImageResource(R.drawable.ic_checkout_pin);
        icon.setColorFilter(dark?0xffa6d1ff:0xff0b59bb);
        icon.setPadding(dp(6),dp(6),dp(6),dp(6));
        GradientDrawable iconBg=new GradientDrawable();
        iconBg.setCornerRadius(dp(9));
        iconBg.setColor(dark?0xff284361:0xffe4efff);
        icon.setBackground(iconBg);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(icon,new LinearLayout.LayoutParams(dp(32),dp(32)));
        LinearLayout copy=new LinearLayout(host);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPaddingRelative(dp(9),0,dp(7),0);
        copy.addView(resultText(title,13,dark?0xffeff7ff:0xff10284c,true,1));
        if (subtitle!=null && !subtitle.isEmpty() && !subtitle.equals(title)) {
            copy.addView(resultText(subtitle,11,dark?0xffb6cce5:0xff46617c,false,2));
        }
        row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        TextView arrow=resultText("›",20,dark?0xffa6d1ff:0xff0b59bb,true,1);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(arrow);
        row.setFocusable(true);
        row.setOnClickListener(v->action.run());
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.topMargin=dp(4);
        results.addView(row,params);
    }

    private TextView resultText(String value,int size,int color,boolean bold,int lines) {
        TextView label=new TextView(host);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(color);
        label.setMaxLines(lines);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (bold) label.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return label;
    }

    private static String address(String name,String full){return full==null||full.trim().isEmpty()?name:full;}
    private int dp(int value){return Math.round(value*host.getResources().getDisplayMetrics().density);}
}
