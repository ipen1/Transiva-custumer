package com.transiva.app;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

/** One inset owner per activity window. No Activity or Window is kept in a static collection. */
public final class CustomerWindowPolicy {
    private CustomerWindowPolicy() {}
    // Retain compatibility with the few older screen appearance expressions during migration.
    public static final int LIGHT_STATUS = 8192, LIGHT_NAVIGATION = 16;

    private static final class State {
        int topColor = 0xff0b7cff, bottomColor = 0xff071426;
        Insets bars = Insets.NONE;
        boolean installed, pip, floatingRide, deliveryFloating;
        boolean imeVisible;
        boolean floatingDispatchPending;
        Runnable floatingInsetsChanged;
        int left, top, right, bottom;
        final BarProtection protection = new BarProtection(this);
    }
    private static State state(Window window) {
        View decor = window.getDecorView();
        Object old = decor.getTag(R.id.transiva_window_policy);
        if (old instanceof State) return (State) old;
        State state = new State();
        decor.setTag(R.id.transiva_window_policy, state);
        return state;
    }
    public static void install(Activity activity) {
        State state=state(activity.getWindow());
        state.floatingRide=activity instanceof PassengerTransportActivityLegacyCore || state.deliveryFloating;
        install(activity.getWindow(),
                Build.VERSION.SDK_INT >= 26 && activity.isInPictureInPictureMode(),
                Build.VERSION.SDK_INT < 35);
    }
    public static void install(Window window) { install(window, false, true); }
    private static void install(Window window, boolean pip, boolean configureDecor) {
        State state = state(window);
        state.pip = pip;
        View decor = window.getDecorView();
        View content = window.findViewById(android.R.id.content);
        if (content == null) return;
        if (!state.installed) {
            state.installed = true;
            // Android 15+ applies this to Transiva's non-floating activity themes.
            // Older devices and full-screen dialogs still need explicit setup.
            if (configureDecor) WindowCompat.setDecorFitsSystemWindows(window, false);
            if (configureDecor && Build.VERSION.SDK_INT >= 29) {
                window.setNavigationBarContrastEnforced(false);
            }
            // Keep the caller's keyboard visibility state and other window flags.
            int softInputMode = window.getAttributes().softInputMode;
            window.setSoftInputMode((softInputMode & ~WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST)
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            state.left = content.getPaddingLeft(); state.top = content.getPaddingTop();
            state.right = content.getPaddingRight(); state.bottom = content.getPaddingBottom();
            decor.getOverlay().add(state.protection);
            decor.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
                state.protection.setBounds(0, 0, r-l, b-t);
                if (r-l != or-ol || b-t != ob-ot) ViewCompat.requestApplyInsets(content);
            });
            ViewCompat.setOnApplyWindowInsetsListener(content, (v, insets) -> {
                Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                        | WindowInsetsCompat.Type.displayCutout());
                Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
                state.bars = state.pip ? Insets.NONE : bars;
                state.imeVisible=insets.isVisible(WindowInsetsCompat.Type.ime()) || ime.bottom>bars.bottom;
                int l = state.pip ? 0 : state.left + bars.left;
                int t = state.pip ? 0 : state.top + (state.floatingRide?0:bars.top);
                int r = state.pip ? 0 : state.right + bars.right;
                int b = state.pip ? 0 : state.bottom + CustomerVisualPerformanceV90.bottomInset(false,state.floatingRide,bars.bottom,ime.bottom);
                if (v.getPaddingLeft()!=l || v.getPaddingTop()!=t || v.getPaddingRight()!=r || v.getPaddingBottom()!=b)
                    v.setPadding(l,t,r,b);
                state.protection.setBounds(0,0,decor.getWidth(),decor.getHeight());
                state.protection.invalidateSelf();
                // Coalesce rapid IME/rotation inset events. Resolve the current listener
                // when it runs, not the stale callback from a previous layout.
                if(state.floatingRide && state.floatingInsetsChanged!=null && !state.floatingDispatchPending) {
                    state.floatingDispatchPending=true;
                    v.post(() -> {
                        state.floatingDispatchPending=false;
                        if(v.isAttachedToWindow() && state.floatingRide && state.floatingInsetsChanged!=null)
                            state.floatingInsetsChanged.run();
                    });
                }
                // Descendants receive zero consumed insets: no duplicate padding in old views.
                return WindowInsetsCompat.CONSUMED;
            });
        }
        applyIcons(window, state);
        ViewCompat.requestApplyInsets(content);
    }
    static void setDeliveryFloatingMap(Window window, boolean enabled, Runnable listener){
        State s=state(window);
        s.deliveryFloating=enabled;s.floatingRide=enabled;s.floatingInsetsChanged=listener;
        s.topColor=enabled?0x95091B30:0xff072450;
        s.bottomColor=enabled?0xA5091B30:0xff071426;
        s.protection.invalidateSelf();applyIcons(window,s);
        View content=window.findViewById(android.R.id.content);
        if(content!=null)ViewCompat.requestApplyInsets(content);
    }
    static void setFloatingRideInsetsListener(Window window, Runnable listener){
        State state=state(window);
        if(state.floatingRide)state.floatingInsetsChanged=listener;
    }
    static Insets floatingRideBars(Window window){
        State s=state(window);
        if(!s.floatingRide)return Insets.NONE;
        return Insets.of(0,s.bars.top,0,s.imeVisible?0:s.bars.bottom);
    }
    public static void status(Window window, int color) {
        State state = state(window); state.topColor = state.floatingRide?0x95091B30:color;
        state.protection.invalidateSelf(); applyIcons(window,state);
    }
    public static void navigation(Window window, int color) {
        State state = state(window); state.bottomColor = state.floatingRide?0xA5091B30:color;
        state.protection.invalidateSelf(); applyIcons(window,state);
    }
    static void setBarColorsIfChanged(Window window, int top, int bottom) {
        State state = state(window);
        if (state.topColor == top && state.bottomColor == bottom) return;
        state.topColor = top;
        state.bottomColor = bottom;
        state.protection.invalidateSelf();
        applyIcons(window, state);
    }

    private static void applyIcons(Window window, State state) {
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(window,window.getDecorView());
        c.setAppearanceLightStatusBars(ColorUtils.calculateLuminance(state.topColor) > .5);
        c.setAppearanceLightNavigationBars(ColorUtils.calculateLuminance(state.bottomColor) > .5);
    }
    public static int appearance(Window window) {
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(window,window.getDecorView());
        return (c.isAppearanceLightStatusBars()?LIGHT_STATUS:0)
                | (c.isAppearanceLightNavigationBars()?LIGHT_NAVIGATION:0);
    }
    public static void appearance(Window window, int flags) {
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(window,window.getDecorView());
        c.setAppearanceLightStatusBars((flags & LIGHT_STATUS)!=0);
        c.setAppearanceLightNavigationBars((flags & LIGHT_NAVIGATION)!=0);
    }
    /** Draws only behind the system bars; does not add views or intercept any touches. */
    private static final class BarProtection extends Drawable {
        final State state; final Paint paint = new Paint();
        BarProtection(State state) { this.state = state; }
        @Override public void draw(Canvas canvas) {
            if (state.pip) return;
            int w=getBounds().width(), h=getBounds().height(); Insets b=state.bars;
            paint.setColor(state.topColor); canvas.drawRect(0,0,w,b.top,paint);
            paint.setColor(state.bottomColor);
            canvas.drawRect(0,h-b.bottom,w,h,paint);
            canvas.drawRect(0,b.top,b.left,h-b.bottom,paint);
            canvas.drawRect(w-b.right,b.top,w,h-b.bottom,paint);
        }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
