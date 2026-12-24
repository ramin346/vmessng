package com.v2ray.ang.brand;

import java.util.regex.Pattern;

public final class Policy {
    public static long sum(long a,long b) {
        if (a<0 || b<0 || Long.MAX_VALUE-a<b) return Long.MAX_VALUE;
        return a+b;
    }
    public static long rank(String version) {
        java.util.regex.Matcher m = Pattern.compile("v([0-9]{1,3})[.]([0-9]{1,3})[.]([0-9]{1,3})(?:-beta[.]([0-9]{1,3}))?").matcher(version);
        if (!m.matches()) return -1;
        long v=0;
        for (int i=1;i<=3;i++) v=v*1000+Integer.parseInt(m.group(i));
        return v*1001+(m.group(4)==null ? 1000 : Integer.parseInt(m.group(4)));
    }
    public static boolean lowVolume(long used,long limit) {
        return limit>0 && limit-used<=limit/10;
    }
    public static boolean lowTime(long expiry,long now) {
        return expiry>0 && expiry-now<=259200;
    }
    public static long order(long ms) {
        return ms>0 ? ms : Long.MAX_VALUE;
    }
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
