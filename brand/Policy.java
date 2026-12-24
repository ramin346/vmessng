package com.v2ray.ang.brand;

import java.util.regex.Pattern;

public final class Policy {
    private static final Pattern LINK = Pattern.compile(
        "https://marzbanpanel\\.cdncloudfare\\.com:8880/sub/[A-Za-z0-9._~-]{3,1024}");
    public static boolean valid(String url) {
        return url != null && LINK.matcher(url).matches() && !url.contains("..");
    }
    public static boolean active(String status, long used, long limit, long expiry, long now) {
        return "active".equals(status) && used >= 0 && (limit == 0 || limit > used)
                && (expiry == 0 || expiry > now);
    }
    public static boolean grace(long checked, long now, long expiry, long wall) {
        return checked > 0 && now >= checked && now - checked < 1800000
                && (expiry == 0 || expiry > wall);
    }
}
