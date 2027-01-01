package com.davenn.glucosebuddy;

public class ReadingTest {
    static int bad;
    static void is(Object got, Object want) { if (!String.valueOf(got).equals(String.valueOf(want))) { bad++; System.out.println("FAIL got " + got + ", want " + want); } }

    public static void main(String[] a) {
        long now = 1_800_000_000_000L, min = 60_000;
        Reading r = Reading.parse("142,3,3,1\n", now);
        is(r.big(now), "142 \u2197"); is(r.small(now), "In range, 3 min ago"); is(r.color(now), Reading.GREEN);
        is(r.big(now + 11 * min), "142 \u2197");
        is(r.big(now + 12 * min), "142"); is(r.small(now + 12 * min), "OLD, 15 min ago"); is(r.color(now + 12 * min), Reading.GREY);
        is(r.big(now + 57 * min), "---"); is(r.small(now + 57 * min), "No reading for over an hour");
        is(Reading.parse("69,6,0,0", now).small(now), "LOW, just now");
        is(Reading.parse("70,4,1,1", now).small(now), "In range, 1 min ago");
        is(Reading.parse("180,4,1,1", now).small(now), "In range, 1 min ago");
        is(Reading.parse("181,1,1,0", now).big(now), "181 \u21c8"); is(Reading.parse("181,1,1,0", now).small(now), "HIGH, 1 min ago");
        is(Reading.parse("120,0,1,1", now).big(now), "120"); is(Reading.parse("120,9,1,1", now).big(now), "120");
        is(Reading.parse("84,4,2,1\n90,88,84\n", now).big(now), "84 \u2192");
        for (String s : new String[] {"0,0,-1,0", "", "<html>bot check</html>", "{\"error\":\"Unauthorized\"}", "a,b,c,d", "142", "99999,4,1,0"}) is(Reading.parse(s, now), null);
        is(Reading.parse(null, now), null);
        System.out.println(bad == 0 ? "Readings: all passed" : bad + " failed");
        System.exit(bad == 0 ? 0 : 1);
    }
}
