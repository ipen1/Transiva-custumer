package com.transiva.app;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.Switch;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.WeakHashMap;

/** Reversible, in-place theme updates. No Activity recreation, request replay, or form reset. */
public final class CustomerAppSettings {
    private static final String PREF="customer_app_settings", KEY_DARK="dark_mode", KEY_THEME="theme_mode", KEY_VIBRATE="vibration_enabled";
    public static final int DARK_PAGE=CustomerThemeColors.PAGE, DARK_CARD=CustomerThemeColors.CARD,
            DARK_CARD_SOFT=CustomerThemeColors.SOFT,DARK_BORDER=CustomerThemeColors.BORDER,
            DARK_TEXT=CustomerThemeColors.TEXT,DARK_MUTED=CustomerThemeColors.MUTED;
    public interface ThemeAware {void onCustomerThemeChanged(boolean dark);}
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final WeakHashMap<Activity,Boolean> ACTIVITIES=new WeakHashMap<>();
    private static final WeakHashMap<View,Snapshot> VIEWS=new WeakHashMap<>();
    private static final WeakHashMap<View,Watcher> ROOTS=new WeakHashMap<>();
    private static final WeakHashMap<View,Boolean> ARTWORK=new WeakHashMap<>();
    private static final WeakHashMap<View,Boolean> OWN_PALETTE=new WeakHashMap<>();
    private static boolean installed;
    private CustomerAppSettings(){}
    private static SharedPreferences prefs(Context c){return c.getApplicationContext().getSharedPreferences(PREF,Context.MODE_PRIVATE);}
    public static String themeMode(Context c){return prefs(c).getString(KEY_THEME,"system");}
    public static boolean isDarkMode(Context c){
        String mode=themeMode(c);
        if ("dark".equals(mode)) return true;
        if ("light".equals(mode)) return false;
        return (c.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }
    public static void setThemeMode(Context c,String mode){
        if (!"light".equals(mode) && !"dark".equals(mode)) mode="system";
        prefs(c).edit().putString(KEY_THEME,mode).remove(KEY_DARK).apply();
        refreshThemes();
    }
    private static void refreshThemes(){
        onMain(()->{
            for(Activity a:new ArrayList<>(ACTIVITIES.keySet()))if(a!=null&&!a.isFinishing()&&!a.isDestroyed())apply(a);
            for(View root:new ArrayList<>(ROOTS.keySet()))if(root!=null){boolean dark=isDarkMode(root.getContext());paint(root,dark,0,dark?DARK_PAGE:0xffffffff);}
        });
    }
    public static boolean isVibrationEnabled(Context c){return prefs(c).getBoolean(KEY_VIBRATE,true);}
    public static void setVibrationEnabled(Context c,boolean value){prefs(c).edit().putBoolean(KEY_VIBRATE,value).apply();}
    public static void setDarkMode(Context context,boolean dark){
        setThemeMode(context,dark?"dark":"light");
    }
    public static void preserveArtwork(View view){if(view!=null)ARTWORK.put(view,true);}
    // The view supplies its own theme colors. Its children can still use the app palette.
    static void preservePalette(View view){OWN_PALETTE.put(view,true);}
    public static void install(Application app){
        if(installed)return;installed=true;
        app.registerComponentCallbacks(new android.content.ComponentCallbacks(){
            public void onConfigurationChanged(android.content.res.Configuration config){ MAIN.post(CustomerAppSettings::refreshThemes); }
            public void onLowMemory(){}
        });
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks(){
            public void onActivityCreated(Activity a,Bundle state){if(owned(a))apply(a);}
            public void onActivityStarted(Activity a){if(owned(a))apply(a);}
            public void onActivityResumed(Activity a){if(owned(a))apply(a);}
            public void onActivityPaused(Activity a){}
            public void onActivityStopped(Activity a){}
            public void onActivitySaveInstanceState(Activity a,Bundle b){}
            public void onActivityDestroyed(Activity a){
                ACTIVITIES.remove(a);View root=a.findViewById(android.R.id.content);Watcher w=ROOTS.remove(root);
                if(w!=null)w.detach();
            }
        });
    }
    private static boolean owned(Activity a){return a.getClass().getName().startsWith("com.transiva.app.");}
    public static void apply(Activity a){
        if(a==null||a.isFinishing()||a.isDestroyed())return;
        onMain(()->{
            boolean dark=isDarkMode(a);ACTIVITIES.put(a,dark);
            CustomerWindowPolicy.install(a);
            boolean home=a instanceof CustomerDashboardActivityScreenCore;
            boolean transport=a instanceof PassengerTransportActivityLegacyCore;
            CustomerWindowPolicy.status(a.getWindow(), home?0xff071d57:transport?0xff072450:dark?0xff05101d:CustomerThemeColors.PRIMARY_BLUE);
            CustomerWindowPolicy.navigation(a.getWindow(), home?0xff0b1633:dark?0xff05101d:0xff071426);
            a.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(dark?DARK_PAGE:CustomerThemeColors.LIGHT_PAGE));
            View decor=a.getWindow().getDecorView();
            CustomerWindowPolicy.appearance(a.getWindow(), CustomerWindowPolicy.appearance(a.getWindow())&~CustomerWindowPolicy.LIGHT_STATUS);
            View root=a.findViewById(android.R.id.content);
            if(root!=null){watch(root);paint(root,dark,0,dark?DARK_PAGE:0xffffffff);}
            if(a instanceof TransivaCallUiActivity)((TransivaCallUiActivity)a).applyCallBars();
        });
    }
    public static void applyToView(Context c,View root){
        if(root==null)return;
        onMain(()->{
            // Callers may pass getRootView(). Keep the OS window/decor outside the theme engine.
            View content=root.findViewById(android.R.id.content);
            View target=content!=null?content:root;
            RupiahGoldText.install(target);
            watch(target);boolean dark=isDarkMode(c);paint(target,dark,0,dark?DARK_PAGE:0xffffffff);
        });
    }
    static Context popupContext(Context context) {
        return new android.view.ContextThemeWrapper(context,
                isDarkMode(context)?R.style.CustomerPopupDark:R.style.CustomerPopupLight);
    }

    private static void onMain(Runnable r){if(Looper.myLooper()==Looper.getMainLooper())r.run();else MAIN.post(r);}
    private static void watch(View root){if(!ROOTS.containsKey(root)){Watcher w=new Watcher(root);ROOTS.put(root,w);root.getViewTreeObserver().addOnPreDrawListener(w);}}
    private static final class Watcher implements ViewTreeObserver.OnPreDrawListener {
        final WeakReference<View> root;boolean painting;
        Watcher(View v){root=new WeakReference<>(v);}
        public boolean onPreDraw(){View v=root.get();if(v!=null&&!painting){painting=true;try{boolean d=isDarkMode(v.getContext());paint(v,d,0,d?DARK_PAGE:0xffffffff);}finally{painting=false;}}return true;}
        void detach(){View v=root.get();if(v!=null&&v.getViewTreeObserver().isAlive())v.getViewTreeObserver().removeOnPreDrawListener(this);}
    }
    private static final int[][] STATES={{-android.R.attr.state_enabled},{android.R.attr.state_enabled,android.R.attr.state_pressed},
            {android.R.attr.state_enabled,android.R.attr.state_focused},{android.R.attr.state_enabled,android.R.attr.state_checked},
            {android.R.attr.state_enabled,android.R.attr.state_selected},{}};
    private static ColorStateList paletteTint(ColorStateList source,boolean dark,int depth) {
        if(source==null)return null;
        int[] colors=new int[STATES.length];
        boolean changed=false;
        for(int i=0;i<colors.length;i++){
            int old=source.getColorForState(STATES[i],source.getDefaultColor());
            colors[i]=dark?CustomerThemeColors.brand(CustomerThemeColors.surface(old,depth))
                    :CustomerThemeColors.lightBlue(old);
            changed|=old!=colors[i];
        }
        return changed?new ColorStateList(STATES,colors):source;
    }

    private static ColorStateList paletteText(ColorStateList source,int background,boolean dark,boolean action) {
        if(source==null)return null;
        int[] colors=new int[STATES.length];
        boolean changed=false;
        for(int i=0;i<colors.length;i++){
            int old=source.getColorForState(STATES[i],source.getDefaultColor());
            colors[i]=action ? CustomerThemeColors.actionForeground(old,background,dark)
                    : CustomerThemeColors.foreground(old,background,dark);
            changed|=old!=colors[i];
        }
        return changed?new ColorStateList(STATES,colors):source;
    }

    static int textSurface(TextView text) {
        Snapshot snapshot=VIEWS.get(text);
        return snapshot!=null && snapshot.ready ? snapshot.bgContext
                : isDarkMode(text.getContext())?DARK_PAGE:0xffffffff;
    }

    /** Text spans draw over the TextView color. Retain their source color through theme changes. */
    private static final class AdaptedForeground extends ForegroundColorSpan {
        final int original;

        AdaptedForeground(int original,int display) {
            super(display);
            this.original=original;
        }
    }

    private static void paintTextSpans(TextView view,Snapshot snapshot,int background,boolean dark,boolean refresh) {
        CharSequence text=view.getText();
        if (snapshot.lastRichText.get()==text && !refresh) return;
        if (!(text instanceof Spanned)) {
            snapshot.lastRichText=new WeakReference<>(text);
            return;
        }
        Spanned styled=(Spanned)text;
        Spannable editable=styled instanceof Spannable?(Spannable)styled:null;
        for (ForegroundColorSpan span:styled.getSpans(0,styled.length(),ForegroundColorSpan.class)) {
            if (!(span instanceof AdaptedForeground) && span.getClass()!=ForegroundColorSpan.class) continue;
            int original=span instanceof AdaptedForeground?((AdaptedForeground)span).original:span.getForegroundColor();
            int color=CustomerThemeColors.foreground(original,background,dark);
            if (color==span.getForegroundColor()) continue;
            if (editable==null) editable=new SpannableString(styled);
            int start=editable.getSpanStart(span),end=editable.getSpanEnd(span),flags=editable.getSpanFlags(span);
            if (start<0 || end<=start) continue;
            editable.removeSpan(span);
            editable.setSpan(color==original?new ForegroundColorSpan(original):new AdaptedForeground(original,color),start,end,flags);
        }
        if (editable!=null && editable!=text) view.setText(editable);
        snapshot.lastRichText=new WeakReference<>(view.getText());
    }

    private static final class Snapshot {
        Drawable original;WeakReference<Drawable> applied=new WeakReference<>(null);
        boolean ready,dark,actionText;int sample,stateHash=Integer.MIN_VALUE,bgContext;
        WeakReference<CharSequence> lastRichText=new WeakReference<>(null);
        ColorStateList link,lastLink;
        ColorStateList text,lastText,hint,lastHint,tint,lastTint,button,lastButton,thumb,lastThumb,track,lastTrack,progress,lastProgress,indeterminate,lastIndeterminate;
    }
    private static void paint(View v,boolean dark,int depth,int inherited){
        if(v instanceof ThemeAware)((ThemeAware)v).onCustomerThemeChanged(dark);
        if(Boolean.TRUE.equals(ARTWORK.get(v)))return;
        if(OWN_PALETTE.containsKey(v)){
            if(v instanceof ViewGroup){
                Snapshot s=VIEWS.get(v);
                if(s==null){s=new Snapshot();VIEWS.put(v,s);}
                Drawable background=v.getBackground();
                if(!s.ready || background!=s.applied.get()){
                    s.sample=CustomerThemeDrawable.sample(background);
                    s.applied=new WeakReference<>(background);
                    s.ready=true;
                }
                paintChildren((ViewGroup)v,dark,depth,CustomerThemeColors.composite(s.sample,inherited));
            }
            return;
        }
        Snapshot s=VIEWS.get(v);if(s==null){s=new Snapshot();VIEWS.put(v,s);}
        Drawable current=v.getBackground();boolean changed=!s.ready||current!=s.applied.get(), mode=!s.ready||s.dark!=dark;
        if(changed)s.original=CustomerThemeDrawable.copy(current);
        ColorStateList tint=v.getBackgroundTintList();boolean tintChanged=!s.ready||tint!=s.lastTint;
        if(tintChanged)s.tint=tint;
        if(changed||mode||tintChanged){
            Drawable copy=CustomerThemeDrawable.copy(s.original);
            if(copy!=null){copy.setState(v.getDrawableState());if(dark)CustomerThemeDrawable.dark(copy,v,depth);else CustomerThemeDrawable.light(copy,v,depth);
                int left=v.getPaddingLeft(),top=v.getPaddingTop(),right=v.getPaddingRight(),bottom=v.getPaddingBottom();
                v.setBackground(copy);
                if(left!=v.getPaddingLeft()||top!=v.getPaddingTop()||right!=v.getPaddingRight()||bottom!=v.getPaddingBottom())v.setPadding(left,top,right,bottom);
            }
            ColorStateList target=paletteTint(s.tint,dark,depth);
            if(v.getBackgroundTintList()!=target)v.setBackgroundTintList(target);
            s.lastTint=v.getBackgroundTintList();s.applied=new WeakReference<>(v.getBackground());
            s.sample=CustomerThemeDrawable.sample(v.getBackground());s.stateHash=java.util.Arrays.hashCode(v.getDrawableState());
            v.invalidateOutline();
        } else if(s.stateHash!=java.util.Arrays.hashCode(v.getDrawableState())) {
            s.sample=CustomerThemeDrawable.sample(v.getBackground());s.stateHash=java.util.Arrays.hashCode(v.getDrawableState());
        }
        int fill=s.sample;
        android.graphics.PorterDuff.Mode tintMode=v.getBackgroundTintMode();
        if(v.getBackground()!=null && s.lastTint!=null
                && (tintMode==null || tintMode==android.graphics.PorterDuff.Mode.SRC_IN)) {
            int tintColor=s.lastTint.getColorForState(v.getDrawableState(),s.lastTint.getDefaultColor());
            if(CustomerThemeColors.alpha(fill)>0)fill=tintColor;
        }
        int background=CustomerThemeColors.composite(fill,inherited);
        if(v instanceof TextView){
            TextView t=(TextView)v;ColorStateList now=t.getTextColors();boolean fresh=!s.ready||now!=s.lastText;
            if(fresh)s.text=now;
            boolean action=t instanceof android.widget.Button && !(t instanceof CompoundButton)
                    || t.isSelected() || t.isClickable() && !(t instanceof EditText);
            boolean contrastChanged=mode||s.bgContext!=background;
            if(fresh||contrastChanged||s.actionText!=action){
                ColorStateList target=paletteText(s.text,background,dark,action);
                if(target!=null && !target.equals(now))t.setTextColor(target);
                s.lastText=t.getTextColors();
                s.actionText=action;
            }
            paintTextSpans(t,s,background,dark,contrastChanged);
            ColorStateList link=t.getLinkTextColors();boolean freshLink=!s.ready||link!=s.lastLink;
            if(freshLink)s.link=link;
            if(freshLink||contrastChanged){
                ColorStateList target=paletteText(s.link,background,dark,false);
                if(target!=null && target!=link)t.setLinkTextColor(target);
                s.lastLink=t.getLinkTextColors();
            }
            if(t instanceof EditText || t.getHint()!=null){ColorStateList hint=t.getHintTextColors();boolean newHint=!s.ready||hint!=s.lastHint;if(newHint)s.hint=hint;
                if(newHint||mode||s.bgContext!=background){ColorStateList target=paletteText(s.hint,background,dark,false);if(target!=null)t.setHintTextColor(target);s.lastHint=t.getHintTextColors();}}
        }
        if(v instanceof CompoundButton){
            CompoundButton button=(CompoundButton)v;ColorStateList now=button.getButtonTintList();boolean fresh=!s.ready||now!=s.lastButton;if(fresh)s.button=now;
            if(fresh||mode){button.setButtonTintList(dark?new ColorStateList(new int[][]{{android.R.attr.state_checked},{}},new int[]{CustomerThemeColors.ACCENT,0xff93a8c0}):s.button);s.lastButton=button.getButtonTintList();}
        }
        if(v instanceof Switch){Switch toggle=(Switch)v;
            boolean freshThumb=!s.ready||toggle.getThumbTintList()!=s.lastThumb, freshTrack=!s.ready||toggle.getTrackTintList()!=s.lastTrack;
            if(freshThumb)s.thumb=toggle.getThumbTintList();if(freshTrack)s.track=toggle.getTrackTintList();
            if(!s.ready)CustomerSwitchStyle.install(toggle);
            if(mode||freshThumb||freshTrack){toggle.setThumbTintList(CustomerSwitchStyle.thumb(dark));
                toggle.setTrackTintList(CustomerSwitchStyle.track(dark));
                s.lastThumb=toggle.getThumbTintList();s.lastTrack=toggle.getTrackTintList();}
        }
        if(v instanceof android.widget.RatingBar){
            if(mode)DriverRatingStars.tint((android.widget.RatingBar)v);
        } else if(v instanceof ProgressBar){ProgressBar p=(ProgressBar)v;
            boolean freshProgress=!s.ready||p.getProgressTintList()!=s.lastProgress, freshIndeterminate=!s.ready||p.getIndeterminateTintList()!=s.lastIndeterminate;
            if(freshProgress)s.progress=p.getProgressTintList();if(freshIndeterminate)s.indeterminate=p.getIndeterminateTintList();
            if(mode||freshProgress||freshIndeterminate){p.setProgressTintList(dark?ColorStateList.valueOf(CustomerThemeColors.ACCENT):s.progress);
                p.setIndeterminateTintList(dark?ColorStateList.valueOf(CustomerThemeColors.ACCENT):s.indeterminate);
                s.lastProgress=p.getProgressTintList();s.lastIndeterminate=p.getIndeterminateTintList();}
        }
        if((mode||s.bgContext!=background) && v instanceof TextView)v.invalidate();
        s.bgContext=background;s.dark=dark;s.ready=true;
        if(v instanceof ViewGroup)paintChildren((ViewGroup)v,dark,depth,background);
    }

    private static void paintChildren(ViewGroup group,boolean dark,int depth,int background){
        for(int i=0;i<group.getChildCount();i++)paint(group.getChildAt(i),dark,depth+1,background);
    }
}
