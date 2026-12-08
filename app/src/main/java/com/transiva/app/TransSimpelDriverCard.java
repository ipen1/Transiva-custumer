package com.transiva.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.text.NumberFormat;
import java.util.Locale;

final class TransSimpelDriverCard extends LinearLayout {
    private final boolean dark;

    TransSimpelDriverCard(Context context, JSONObject driver, Runnable select) {
        super(context);
        dark = CustomerAppSettings.isDarkMode(context);
        setOrientation(VERTICAL);
        setPaddingRelative(dp(10), dp(8), dp(8), dp(8));
        setBackground(CustomerUiPrimitives.roundStroke(context, dark ? "#182538" : "#FFFFFF",
                dark ? "#304359" : "#DFE8F4", dp(15), 1));
        CustomerAppSettings.preservePalette(this);

        String name = driver.optString("name", "Kurir Transiva");
        String state = driver.optString("driver_state", "unavailable");
        boolean standby = "idle".equals(state);
        boolean busy = "busy".equals(state);
        String status = standby ? "Standby" : busy ? "Sibuk"
                : "offline".equals(driver.optString("driver_presence")) ? "Offline" : "Belum tersedia";
        String accent = standby ? (dark ? "#91E7BF" : "#116944")
                : busy ? (dark ? "#FFD58F" : "#84500A") : (dark ? "#C5D1DF" : "#506176");
        String tint = standby ? (dark ? "#1D493B" : "#E0F5EA")
                : busy ? (dark ? "#4A371D" : "#FFF0D7") : (dark ? "#29394B" : "#EDF2F8");

        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        addView(row, new LayoutParams(-1, -2));
        row.addView(avatar(name, driver.optString("photo")), new LayoutParams(dp(40), dp(40)));

        LinearLayout details = new LinearLayout(context);
        details.setOrientation(VERTICAL);
        LayoutParams width = new LayoutParams(0, -2, 1);
        width.setMarginStart(dp(10));
        width.setMarginEnd(dp(6));
        row.addView(details, width);

        TextView title = text(name, 14, dark ? "#EBF3FE" : "#112B48", true);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        details.addView(title);
        details.addView(metadata(driver));

        LinearLayout chip = new LinearLayout(context);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPaddingRelative(dp(7), dp(2), dp(7), dp(2));
        chip.setBackground(CustomerUiPrimitives.round(tint, dp(10)));
        CustomerAppSettings.preservePalette(chip);
        View dot = new View(context);
        dot.setBackground(CustomerUiPrimitives.round(accent, dp(4)));
        dot.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        CustomerAppSettings.preservePalette(dot);
        LayoutParams dotSize = new LayoutParams(dp(6), dp(6));
        dotSize.setMarginEnd(dp(5));
        chip.addView(dot, dotSize);
        chip.addView(text(status, 10, accent, true));
        LayoutParams chipSize = new LayoutParams(-2, -2);
        chipSize.topMargin = dp(4);
        details.addView(chip, chipSize);

        if (standby || busy) {
            Button button = action(name, busy, select);
            boolean narrow = getResources().getConfiguration().screenWidthDp < 330
                    || getResources().getConfiguration().fontScale > 1.25f;
            if (narrow) {
                LayoutParams bottom = new LayoutParams(-2, -2);
                bottom.gravity = Gravity.END;
                addView(button, bottom);
            } else {
                row.addView(button, new LayoutParams(-2, -2));
            }
        }
    }

    private FrameLayout avatar(String name, String value) {
        Context context = getContext();
        FrameLayout avatar = new FrameLayout(context);
        avatar.setBackground(CustomerUiPrimitives.round(dark ? "#283B54" : "#E8F1FF", dp(13)));
        CustomerAppSettings.preservePalette(avatar);
        avatar.setClipToOutline(true);
        avatar.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        TextView initials = text(CallPeerIdentity.initials(name), 13, dark ? "#C1DBFF" : "#1658A5", true);
        initials.setGravity(Gravity.CENTER);
        avatar.addView(initials, new FrameLayout.LayoutParams(-1, -1));
        String url = CallPeerIdentity.photoUrl(value);
        if (!url.isEmpty()) {
            ImageView image = new ImageView(context);
            avatar.addView(image, new FrameLayout.LayoutParams(-1, -1));
            RemoteImageLoader.loadCenterCrop(image, url, 0);
        }
        return avatar;
    }

    private Button action(String name, boolean busy, Runnable select) {
        Button button = new Button(getContext());
        button.setAllCaps(false);
        button.setText(busy ? "Antre" : "Pilih");
        button.setTextSize(12);
        button.setTextColor(dark ? 0xFF10233B : Color.WHITE);
        button.setContentDescription((busy ? "Antre dengan " : "Pilih ") + name);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setMinWidth(dp(64));
        button.setMinimumWidth(dp(64));
        button.setPaddingRelative(dp(12), 0, dp(12), 0);
        button.setStateListAnimator(null);
        String fill = busy ? (dark ? "#FFD58F" : "#875209") : (dark ? "#9CC9FF" : "#075CC5");
        button.setBackground(new InsetDrawable(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF),
                CustomerUiPrimitives.round(fill, dp(10)), null), 0, dp(6), 0, dp(6)));
        button.setBackgroundTintList(null);
        CustomerAppSettings.preservePalette(button);
        button.setOnClickListener(v -> select.run());
        return button;
    }

    private TextView metadata(JSONObject driver) {
        int distance = driver.optInt("distance_band_km", -1);
        String range = distance < 0 ? "Jarak belum tersedia"
                : distance == 0 ? "< 1 km" : distance + "–" + (distance + 1) + " km";
        double rating = driver.optDouble("rating");
        TextView label = text(range + "  ·  Belum dinilai", 12, dark ? "#BCCCE0" : "#455B73", false);
        if (!(rating >= 1 && rating <= 5)) return label;
        NumberFormat decimal = NumberFormat.getNumberInstance(new Locale("id", "ID"));
        decimal.setMinimumFractionDigits(1);
        decimal.setMaximumFractionDigits(1);
        String prefix = range + "  ·  ";
        SpannableString line = new SpannableString(prefix + "★ " + decimal.format(rating));
        line.setSpan(new ForegroundColorSpan(Color.parseColor(dark ? "#FFD184" : "#83510C")),
                prefix.length(), line.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setText(line);
        return label;
    }

    private TextView text(String value, int size, String color, boolean bold) {
        TextView view = CustomerUiPrimitives.text(getContext(), value, size, color, bold);
        CustomerAppSettings.preservePalette(view);
        return view;
    }

    private int dp(int value) { return CustomerUiPrimitives.dp(getContext(), value); }
}
