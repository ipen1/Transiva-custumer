package com.transiva.app;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Partitions the restaurant catalog independently from search and checkout. */
final class FoodRestaurantGrid {
    interface CardFactory { View create(JSONObject restaurant); }

    private FoodRestaurantGrid() {}

    static int inset(int availableWidth, int outerPadding, int maxWidth) {
        return outerPadding + Math.max(0, availableWidth - maxWidth) / 2;
    }

    static int columns(float width, float fontScale) {
        if (width < 270 || fontScale >= 1.6f) return 1;
        return width >= 550 && fontScale <= 1.2f ? 3 : 2;
    }

    static void add(Context context, LinearLayout parent, List<JSONObject> data,
                    int columns, int gap, CardFactory factory) {
        for (int i = 0; i < data.size(); i += columns) {
            List<JSONObject> stores = new ArrayList<>(data.subList(i, Math.min(i + columns, data.size())));
            String key = "merchant-row:" + stores.get(0).optInt("id");
            FoodDeferredCard row = new FoodDeferredCard(context, key, columns + ":" + stores, () -> {
                LinearLayout group = new LinearLayout(context);
                group.setBaselineAligned(false);
                LinearLayout.LayoutParams groupParams = new LinearLayout.LayoutParams(-1, -2);
                groupParams.bottomMargin = gap;
                group.setLayoutParams(groupParams);
                for (int column = 0; column < columns; column++) {
                    View cell = column < stores.size() ? factory.create(stores.get(column)) : new View(context);
                    LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(0, -1, 1);
                    if (column > 0) slot.setMarginStart(gap);
                    group.addView(cell, slot);
                }
                return group;
            });
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
            rowParams.bottomMargin = gap;
            parent.addView(row, rowParams);
        }
    }
}
