package com.transiva.app;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

final class TransDigitalLinkPolicy {
    static final String STORE_URL = "https://transiva.gamesquad.id/";

    private TransDigitalLinkPolicy() {}

    static boolean isStore(String value) {
        return "transiva.gamesquad.id".equals(httpsHost(value));
    }

    static String httpsHost(String value) {
        if (value == null) return "";
        try {
            URI uri = new URI(value);
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null || uri.getRawUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)) return "";
            return host.toLowerCase(Locale.ROOT);
        } catch (URISyntaxException ignored) {
            return "";
        }
    }

    static String paymentPackage(String scheme) {
        if (scheme == null) return "";
        switch (scheme.toLowerCase(Locale.ROOT)) {
            case "dana": return "id.dana";
            case "gopay": return "com.gojek.gopay";
            case "gojek": return "com.gojek.app";
            case "shopeepay": return "com.shopee.id";
            case "ovo": return "ovo.id";
            case "linkaja": return "com.telkom.mwallet";
            default: return "";
        }
    }
}
