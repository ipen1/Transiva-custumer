package com.transiva.app;

import android.widget.ImageView;

import org.json.JSONObject;

import java.net.URI;

final class TransShopImages {
    private TransShopImages() {}

    static String field(JSONObject row, String... names) {
        if (row != null) for (String name : names) {
            String value = row.optString(name, "").trim();
            if (!value.isEmpty() && !"null".equalsIgnoreCase(value)) return value;
        }
        return "";
    }

    static String shop(JSONObject row) {
        String photo = field(row,"logo_url","photo_url","image_url","banner","profile_image_url","profile_photo_url",
                "store_photo_url","shop_photo_url","logo","photo","image","foto_profil","foto_toko");
        if (photo.endsWith("default-restaurant.png") || photo.endsWith("default-food.png")
                || photo.endsWith("no-image.png")) return "";
        // POS uses food_restaurants.banner, with the same relative paths as TransFood.
        return row != null && row.optString("id").startsWith("pos:") ? ImageUrlResolver.resolve(photo) : photo;
    }

    static String product(JSONObject row) {
        return field(row,"image_url","photo_url","product_image_url","product_photo_url","image","photo","foto","foto_produk");
    }

    static String url(String raw) {
        try {
            if (raw == null || raw.trim().isEmpty()) return "";
            String path = raw.trim().replace("\\","/");
            if (path.startsWith("//")) path = "https:" + path;
            if (!path.startsWith("/") && !path.startsWith("server/") && !path.startsWith("http")
                    && !path.startsWith("uploads/restaurants/")) path = "server/" + path;
            URI uri = new URI(ImageUrlResolver.resolve(path)).normalize();
            return "https".equalsIgnoreCase(uri.getScheme()) && "transiva.my.id".equalsIgnoreCase(uri.getHost())
                    && uri.getUserInfo()==null ? uri.toASCIIString() : "";
        } catch (Exception ignored) { return ""; }
    }

    static void load(ImageView view, String raw) { load(view, raw, false); }
    static void load(ImageView view, String raw, boolean full) {
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        RemoteImageLoader.loadPreserveScale(view, url(raw), 0);
    }
}
