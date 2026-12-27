package com.transiva.app;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import android.content.Context;

/** Only server-priced route geometry is eligible for a checkout road line. */
final class SmartRoutingQuote {
    final JSONArray points;
    final List<Integer> legEnds;
    final String hash;
    final boolean detour, etaUncertain, localVerified, localRetryPending, localRecovery;
    final String providerEngine, localStatus, googleState, defaultStatus;
    final boolean overshoot;
    final boolean catalogChecked;
    final JSONArray options;
    private SmartRoutingQuote(JSONArray points,List<Integer> ends,String hash,boolean detour,boolean etaUncertain,boolean localVerified,boolean localRetryPending,boolean localRecovery,String providerEngine,JSONArray options,boolean catalogChecked,String localStatus,String googleState,String defaultStatus,boolean overshoot) {
        this.defaultStatus=defaultStatus;this.overshoot=overshoot;this.catalogChecked=catalogChecked;this.localStatus=localStatus;this.googleState=googleState;
        this.points=points;this.legEnds=ends;this.hash=hash;this.detour=detour;
        this.etaUncertain=etaUncertain;this.localVerified=localVerified;this.localRetryPending=localRetryPending;this.localRecovery=localRecovery;this.providerEngine=providerEngine;this.options=options==null?new JSONArray():options;
    }
    static String key(double a,double b,double x,double y,JSONArray stops) {
        StringBuilder out=new StringBuilder(String.format(Locale.US,"%.7f,%.7f>%.7f,%.7f",a,b,x,y));
        for(int i=0;stops!=null&&i<stops.length();i++){
            JSONObject w=stops.optJSONObject(i);
            if(w!=null)out.append(String.format(Locale.US,"|%.7f,%.7f",w.optDouble("latitude"),w.optDouble("longitude")));
        }
        return out.toString();
    }
    /** A choice is keyed by the exact ordered pins; map layer is never part of it.
     * Explicit user selection is distinct from a provisional server default. */
    static final class Choice {
        interface Clock { long now(); }
        private final Clock clock;
        Choice(){this(android.os.SystemClock::elapsedRealtime);}
        Choice(Clock clock){this.clock=clock;}
        private String key="",hash="";
        private boolean explicit;
        private long validUntil;
        private String recoveryKey="";
        private int recoveryAttempts;
        private boolean recoveryArmed;
        // Explicit intent survives local TTL. Server alone decides whether
        // the exact route is still valid; never silently fall back to automatic.
        String requestedChoice(String current){return explicit&&key.equals(current)?hash:"";}
        String get(String current){
            if(!key.equals(current)||clock.now()>=validUntil)return "";
            return hash;
        }
        void set(String current,String value){
            if(value==null||value.isEmpty()){clear();return;}
            key=current;hash=value;explicit=true;recoveryArmed=false;
            validUntil=clock.now()+300000L;
        }
        void remember(String current,SmartRoutingQuote road){
            if(!current.equals(recoveryKey)){recoveryKey=current;recoveryAttempts=0;recoveryArmed=false;}
            recoveryArmed=false;
            if(explicit&&current.equals(key)&&road.hash.equals(hash))return;
            boolean preserve=current.equals(key)&&road.hash.equals(hash)
                    &&clock.now()<validUntil;
            if(preserve)return;
            key=current;hash=road.hash;explicit=false;
            // A detour without a connector or an unresolved local probe is
            // not silently pinned for the same duration as a good route.
            long ttl=!road.localVerified&&road.localRetryPending?5000L:!road.localVerified&&road.detour?20000L:180000L;
            validUntil=clock.now()+ttl;
        }
        // Two bounded retries per ordered pin/profile key; never override manual choice.
        boolean armLocalRecovery(String current,SmartRoutingQuote road){
            if(!current.equals(recoveryKey)){recoveryKey=current;recoveryAttempts=0;recoveryArmed=false;}
            if(road==null||road.localVerified||!road.localRetryPending||explicit||!current.equals(key)||!road.hash.equals(hash)||recoveryArmed||recoveryAttempts>=2)return false;
            recoveryArmed=true;return true;
        }
        long recoveryDelayMs(){return recoveryAttempts==0?5000L:18000L;}
        boolean beginLocalRecovery(String current,SmartRoutingQuote road){
            if(road==null||explicit||!recoveryArmed||recoveryAttempts>=2||!current.equals(recoveryKey)||!current.equals(key)||!road.hash.equals(hash))return false;
            recoveryArmed=false;recoveryAttempts++;key="";hash="";explicit=false;validUntil=0;return true;
        }
        void clear(){key="";hash="";explicit=false;validUntil=0;recoveryArmed=false;}
    }
    JSONObject optionFor(String chosen){
        for(int i=0;i<options.length();i++){
            JSONObject o=options.optJSONObject(i);
            if(o!=null&&chosen.equals(o.optString("route_hash")))return o;
        }
        return null;
    }
    static final String REQUEST_GOOGLE="request_google_route";
    interface Selection {void selected(String hash);}
    String suffix() {
        if(localVerified)return (localRecovery?" · Jalan lokal terverifikasi":" · Jalan pintas")+(overshoot?" · Periksa putar balik":etaUncertain?" · ETA perkiraan":"");
        if(localRetryPending)return " · Lokal belum tersedia";
        if(overshoot)return " · Periksa putar balik";
        if("google_routes".equals(providerEngine))return " · Google Maps"+(etaUncertain?" · ETA perkiraan":detour?" · Periksa rute":"");
        if(detour)return " · Periksa rute";
        if(etaUncertain)return " · ETA perkiraan";
        return options.length()>1?" · Rute ▾":"";
    }
    void choose(Context context,Selection onSelected) {
        ArrayList<String> labels=new ArrayList<>(),hashes=new ArrayList<>();
        Locale id=new Locale("id","ID");
        for(int i=0;i<Math.min(3,options.length());i++){
            JSONObject option=options.optJSONObject(i);
            if(option==null)continue;
            String h=option.optString("route_hash");
            double km=option.optDouble("distance_km",Double.NaN);int minutes=option.optInt("duration_minutes",0);
            if(!h.matches("[a-f0-9]{64}")||!Double.isFinite(km)||km<0||minutes<=0||hashes.contains(h))continue;
            String label=option.optString("label","Alternatif");
            if(!label.equals("Rute terbaik")&&!label.equals("Rute terpendek")&&!label.equals("Rute tercepat")&&!label.equals("Jalan lokal"))label="Alternatif";
            labels.add((hash.equals(h)?"✓ ":"")+label+" · "+String.format(id,"%.1f km · ±%d menit",km,minutes)
                    +(option.optBoolean("local_recovery")?" · Jalan lokal terverifikasi":option.optBoolean("local_verified")?" · Jalan pintas terverifikasi":"google_routes".equals(option.optString("provider_engine"))?" · Google Maps":option.optBoolean("paved_preference")?" · Prioritas aspal":"")
                    +(option.optBoolean("eta_low_confidence")?" (ETA perkiraan)":""));
            hashes.add(h);
        }
        TransivaAlertDialogBuilder builder=new TransivaAlertDialogBuilder(context);
        builder.setTitle("Pilihan rute");
        if(labels.size()<2){
            builder.setMessage((detour?"Rute memutar; periksa pin dan akses jalan. ":etaUncertain?"Estimasi waktu masih berdasarkan model jalan. ":"")
                    +"Belum ada alternatif jalan yang terverifikasi.");
        }else builder.setItems(labels.toArray(new String[0]),(d,i)->{
            String chosen=hashes.get(i);onSelected.selected(chosen);
        });
        if(localRetryPending||(detour&&!localVerified))
            builder.setPositiveButton("Hitung ulang",(d,w)->onSelected.selected(""));
        else if(labels.size()<2)builder.setPositiveButton("Cari alternatif",(d,w)->onSelected.selected(""));
        builder.setNegativeButton("Tutup",null).show();
    }
    private static String kind(JSONObject option){
        String kind=option.optString("kind");
        if("local".equals(kind)||"google".equals(kind)||"default".equals(kind))return kind;
        if(option.optBoolean("local_verified"))return "local";
        return "google_routes".equals(option.optString("provider_engine"))?"google":"default";
    }
    private static String engineLabel(String engine){
        if("osrm".equals(engine))return "OSRM";
        if("valhalla".equals(engine))return "Valhalla";
        if("graphhopper".equals(engine))return "GraphHopper";
        return "Provider jalan";
    }
    static int categoryColor(String category){
        return "local".equals(category)?0xFF16A34A:"google".equals(category)?0xFFD97706:0xFF1673D9;
    }
    String defaultMessage(){
        if("not_configured".equals(defaultStatus))return "Provider motor/mobil belum dikonfigurasi";
        if("timeout".equals(defaultStatus))return "Provider tidak merespons";
        if("invalid_route".equals(defaultStatus))return "Respons belum lolos validasi";
        if("no_route".equals(defaultStatus))return "Jalan tidak ditemukan";
        return "Provider belum tersedia";
    }
    String localMessage(){
        if("not_applicable".equals(localStatus))return "Tidak ada konektor relevan";
        if("not_connected".equals(localStatus))return "Sambungan belum lolos validasi";
        if("provider_unavailable".equals(localStatus))return "Provider sambungan tidak tersedia";
        if("pending".equals(localStatus)||"incomplete".equals(localStatus))return "Pencarian terbatas · cari ulang";
        return "Belum tersedia";
    }
    private int dp(Context ctx,int n){return Math.round(n*ctx.getResources().getDisplayMetrics().density);}
    void chooseCatalog(Context context,TransivaGoogleMapView map,Selection onSelected){
        String[] kinds={"default","local","google"};
        String[] hashes={"","",""};android.widget.RadioButton[] buttons=new android.widget.RadioButton[3];
        android.widget.LinearLayout group=new android.widget.LinearLayout(context);group.setOrientation(android.widget.LinearLayout.VERTICAL);
        group.setPadding(dp(context,18),dp(context,8),dp(context,18),dp(context,8));
        int[] selected={-1};
        final android.app.AlertDialog[] activeDialog={null};
        for(int i=0;i<3;i++){
            JSONObject found=null;
            for(int j=0;j<options.length();j++){
                JSONObject o=options.optJSONObject(j);
                if(o!=null&&kinds[i].equals(kind(o))&&o.optString("route_hash").matches("[a-f0-9]{64}")
                        &&Double.isFinite(o.optDouble("distance_km",Double.NaN))&&o.optDouble("distance_km")>=0&&o.optInt("duration_minutes")>0){found=o;break;}
            }
            String name=i==0?"Rute 1 · Default"+(found==null?"":" "+engineLabel(found.optString("provider_engine"))):i==1?"Rute 2 · Prioritas lokal":"Rute 3 · Smart Google Maps";
            String details;
            if(found==null)details=i==0?defaultMessage()+" · Ketuk untuk mencari":i==1?localMessage()+" · Ketuk untuk mencari":"quota_or_ledger".equals(googleState)?"Kuota Google belum tersedia":"timeout".equals(googleState)?"Google tidak merespons":"not_attempted".equals(googleState)?"Opsional · ketuk untuk mencari (kuota Google)":"Ketuk untuk mencoba Google";
            else{
                hashes[i]=found.optString("route_hash");
                details=String.format(new Locale("id","ID"),"%.1f km · ±%d menit",found.optDouble("distance_km"),found.optInt("duration_minutes"));
                if(found.has("fare_preview")&&!found.isNull("fare_preview"))details+=" · "+(found.optBoolean("fare_preview_verified")?"":"Est. ")+"Rp"+java.text.NumberFormat.getIntegerInstance(new Locale("id","ID")).format(found.optLong("fare_preview"));
                else if(found.has("fare_before_discount"))details+=" · Rp"+java.text.NumberFormat.getIntegerInstance(new Locale("id","ID")).format(found.optLong("fare_before_discount"))+" sebelum diskon";
                if(found.optBoolean("recommended"))details+=" · Disarankan";
                if(found.optBoolean("eta_low_confidence"))details+=" · ETA perkiraan";
            }
            android.widget.RadioButton button=new android.widget.RadioButton(context);buttons[i]=button;
            button.setText(name+"\n"+details);button.setTextSize(14);button.setPadding(dp(context,10),dp(context,10),dp(context,10),dp(context,10));
            button.setButtonTintList(android.content.res.ColorStateList.valueOf(categoryColor(kinds[i])));
            android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();bg.setColor(0xFFF3F7FC);bg.setCornerRadius(dp(context,13));bg.setStroke(dp(context,1),categoryColor(kinds[i]));button.setBackground(bg);
            button.setTextColor(0xFF173153);button.setEnabled(true);button.setAlpha(found==null?.75f:1f);
            android.widget.LinearLayout.LayoutParams lp=new android.widget.LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(context,8);group.addView(button,lp);
            if(hash.equals(hashes[i]))selected[0]=i;
            final int index=i;
            // Apply a validated selection immediately. Native dialog buttons can
            // be clipped/hidden on short screens; never require a second tap.
            button.setOnClickListener(v->{
                if(activeDialog[0]!=null)activeDialog[0].dismiss();
                onSelected.selected(hashes[index].isEmpty()?(index==2?REQUEST_GOOGLE:""):hashes[index]);
            });
        }
        if(selected[0]>=0)buttons[selected[0]].setChecked(true);
        android.widget.ScrollView scroll=new android.widget.ScrollView(context);scroll.addView(group);
        android.app.AlertDialog dialog=new TransivaAlertDialogBuilder(context).setTitle("Pilih rute perjalanan").setView(scroll)
                .setPositiveButton(catalogChecked?"Cari ulang gratis":"Cari rute gratis",(d,w)->onSelected.selected(""))
                .setNegativeButton("Tutup",null).create();
        activeDialog[0]=dialog;
        dialog.setOnDismissListener(d->{if(map!=null)map.clearCatalogPreview();});
        if(map!=null)map.showCatalogPreview(options,hash);
        dialog.show();
        if(dialog.getWindow()!=null)dialog.getWindow().setGravity(android.view.Gravity.BOTTOM);
    }
    static SmartRoutingQuote parse(JSONObject json,String expectedProfile,int stops) {
        if(json==null||!expectedProfile.equals(json.optString("route_profile")))return null;
        String hash=json.optString("route_hash","");
        JSONArray coords=json.optJSONArray("route_geometry"),ends=json.optJSONArray("route_leg_ends");
        if(!hash.matches("[a-f0-9]{64}")||coords==null||coords.length()<2||coords.length()>50000
                ||ends==null||ends.length()!=stops)return null;
        try {
            JSONArray points=new JSONArray();
            for(int i=0;i<coords.length();i++){
                JSONArray xy=coords.getJSONArray(i);
                double lng=xy.getDouble(0),lat=xy.getDouble(1);
                if(!Double.isFinite(lat)||!Double.isFinite(lng)||Math.abs(lat)>90||Math.abs(lng)>180)return null;
                points.put(new JSONArray().put(lat).put(lng));
            }
            List<Integer> indices=new ArrayList<>();
            int previous=0;
            boolean distinct=true;
            for(int i=0;i<ends.length();i++){
                int end=ends.getInt(i);
                if(end<previous||end>=points.length())return null;
                if(end==previous||end==points.length()-1)distinct=false;
                indices.add(end);previous=end;
            }
            return new SmartRoutingQuote(points,distinct?indices:null,hash,json.optBoolean("route_detour_detected"),json.optBoolean("route_eta_low_confidence"),json.optBoolean("route_local_verified"),json.optBoolean("route_local_retry_pending"),json.optBoolean("route_local_recovery"),json.optString("route_provider_engine",""),json.optJSONArray("route_options"),json.optBoolean("route_catalog_checked"),json.optString("route_local_status"),json.optString("route_google_state"),json.optString("route_default_status"),json.optBoolean("route_destination_overshoot"));
        } catch (Exception invalid) {return null;}
    }

    void draw(TransivaGoogleMapView map,JSONArray stops){
        if(map==null)return;
        map.setWaypoints(stops);
        map.drawCheckoutRoute(points,legEnds,hash);
    }
}
