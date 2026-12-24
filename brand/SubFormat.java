package com.v2ray.ang.brand;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Base64;

public final class SubFormat {
    private SubFormat() {}

    public static long expiry(String value) {
        String s = value.trim().replace(' ', 'T');
        if (s.matches("[0-9]+")) {
            long time = Long.parseLong(s);
            return s.length() == 13 ? time / 1000 : time;
        }
        try {
            return OffsetDateTime.parse(s).toEpochSecond();
        } catch (DateTimeParseException e) {
            // Older panel builds serialize UTC without an offset.
            return LocalDateTime.parse(s).toEpochSecond(ZoneOffset.UTC);
        }
    }

    public static String clean(String data) {
        return data.replace("\uFEFF","").replace("\u200E","").replace("\u200F","")
            .replace("\u200B","").trim();
    }

    public static String decode(String data) {
        String s = clean(data);
        if (s.startsWith("[") || s.startsWith("{") || s.startsWith("<") || s.contains("://")) return s;
        String b64 = s.replaceAll("\\s+","").replace('-','+').replace('_','/');
        try {
            return clean(new String(Base64.getDecoder().decode(b64), java.nio.charset.StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    public static boolean slashOnly(String source, String target) {
        return target != null && (source + "/").equals(target);
    }
}
