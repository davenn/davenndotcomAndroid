package com.davenn.glucosebuddy;

/**
 * One reading, and how to say it. Ages like the Garmin app does: an old number shown as
 * current is worse than none. Plain Java, so test/run.sh can check it without Android.
 */
final class Reading {
    static final int LOW = 70, HIGH = 180;
    static final int OLD_AFTER = 15, GONE_AFTER = 60; // minutes

    static final int RED = 0xFFFF6B6B, GREEN = 0xFF5FD38D, YELLOW = 0xFFFFC93C, GREY = 0xFFA8A8A8;

    // Indexed by bg_embed's trend number. 0 is unknown.
    private static final String[] ARROWS = {"", "\u21c8", "\u2191", "\u2197", "\u2192", "\u2198", "\u2193", "\u21ca"};

    final int mgdl, trend;
    final long at; // ms. Kept instead of minutes_ago, so the number ages between fetches.

    Reading(int mgdl, int trend, long at) {
        this.mgdl = mgdl;
        this.trend = trend;
        this.at = at;
    }

    /** Reads bg_embed's "mgdl,trend,minutes_ago,in_range". Null when nothing is stored or it makes no sense. */
    static Reading parse(String body, long now) {
        if (body == null) return null;
        String[] p = body.trim().split("\n")[0].trim().split(",");
        if (p.length < 3) return null;
        try {
            int mgdl = Integer.parseInt(p[0].trim()), trend = Integer.parseInt(p[1].trim());
            long ago = Long.parseLong(p[2].trim());
            if (mgdl <= 0 || mgdl > 1000) return null; // 0 means nothing stored yet, not a low
            if (trend < 0 || trend >= ARROWS.length) trend = 0;
            return new Reading(mgdl, trend, now - Math.max(0, ago) * 60_000L);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    long minutes(long now) { return Math.max(0, (now - at) / 60_000L); }

    boolean gone(long now) { return minutes(now) >= GONE_AFTER; }

    boolean old(long now) { return minutes(now) >= OLD_AFTER; }

    /** "142 ↗", or dashes once it is an hour old. No arrow on an old reading: it has moved since. */
    String big(long now) {
        if (gone(now)) return "---";
        return old(now) || trend == 0 ? String.valueOf(mgdl) : mgdl + " " + ARROWS[trend];
    }

    /** "In range, 3 min ago" */
    String small(long now) {
        long m = minutes(now);
        if (gone(now)) return "No reading for over an hour";
        String ago = m < 1 ? "just now" : m + " min ago";
        if (old(now)) return "OLD, " + ago;
        return (mgdl < LOW ? "LOW" : mgdl > HIGH ? "HIGH" : "In range") + ", " + ago;
    }

    int color(long now) { return old(now) ? GREY : mgdl < LOW ? RED : mgdl > HIGH ? YELLOW : GREEN; }
}
