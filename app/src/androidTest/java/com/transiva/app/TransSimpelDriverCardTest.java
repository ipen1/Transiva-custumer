package com.transiva.app;

import android.app.Instrumentation;
import android.content.Context;
import android.content.res.Configuration;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class TransSimpelDriverCardTest {
    @Test public void driverCardsWrapContentInAFullHeightViewport() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.runOnMainSync(() -> {
            Context base = instrumentation.getTargetContext();
            for (int width : new int[]{320, 400, 700}) {
                Configuration config = new Configuration(base.getResources().getConfiguration());
                config.screenWidthDp = width;
                config.fontScale = width == 320 ? 1.4f : 1f;
                Context context = base.createConfigurationContext(config);
                ScrollView viewport = new ScrollView(context);
                viewport.setFillViewport(true);
                LinearLayout list = new LinearLayout(context);
                list.setOrientation(LinearLayout.VERTICAL);
                viewport.addView(list, new ScrollView.LayoutParams(-1, -2));

                for (String state : new String[]{"idle", "unavailable"}) {
                    list.removeAllViews();
                    View card = new TransSimpelDriverCard(context, driver(state), () -> {});
                    list.addView(card, new LinearLayout.LayoutParams(-1, -2));
                    viewport.measure(exact(context, width), exact(context, 640));
                    assertTrue("A single " + state + " card must fit below 160 dp at width " + width,
                            card.getMeasuredHeight() > 0 && card.getMeasuredHeight() <= pixels(context, 160));
                }
            }
        });
    }

    private static int exact(Context context, int dp) {
        return View.MeasureSpec.makeMeasureSpec(pixels(context, dp), View.MeasureSpec.EXACTLY);
    }

    private static int pixels(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    private static JSONObject driver(String state) {
        try {
            return new JSONObject().put("name", "Melisa Cristy Angeline")
                    .put("driver_state", state).put("driver_presence", "idle".equals(state) ? "online" : "offline")
                    .put("rating", 5).put("distance_band_km", 10);
        } catch (JSONException failure) {
            throw new AssertionError(failure);
        }
    }
}
