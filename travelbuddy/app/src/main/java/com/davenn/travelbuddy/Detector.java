package com.davenn.travelbuddy;

import com.davenn.travelbuddy.Airports.Airport;

import java.util.Properties;

/**
 * Turns a stream of occasional locations into flights and trips.
 *
 * A flight is a jump: two fixes in a row, both on the ground, too far apart for the
 * time between them to have been driven. Nothing needs to be running in the air, so
 * airplane mode is fine. A jump is only believed once a second fix nearby agrees,
 * because one stray location (some in-flight Wi-Fi reports one) looks the same.
 *
 * No Android classes here, so it can be tested on any computer (see test/).
 */
final class Detector {
    interface Out {
        /** The phone was last on the ground at lastSeen and first at firstSeen. */
        void flew(Airport from, Airport to, long lastSeen, long firstSeen);
        /** Left the airport after landing, so that was a final destination. */
        void leftAirport();
        /** Back home after at least one flight. */
        void home(long t);
        /** Another fix in a few minutes would settle something. */
        void checkSoon();
    }

    private static final double MIN_FLIGHT_KM = 120;
    private static final double FASTER_THAN_DRIVING = 180;   // km/h
    private static final double DRIVING = 150;               // km/h
    private static final float AIRBORNE = 60;                // m/s, about 135 mph
    private static final long CONFIRM_MS = 3 * 60_000;
    private static final long HOUR = 3_600_000;
    static final double HOME_KM = 12;

    private final Airports airports;
    private Fix ground;       // last fix believed
    private Fix jumped;       // far-away fix waiting for a second one to agree
    private String airport;   // last airport the phone was at
    private long airportT;
    private String landed;    // airport just landed at, until the phone leaves it
    private boolean tripOpen;
    private int homeHits;

    Detector(Airports airports) { this.airports = airports; }

    void onFix(Fix f, Fix home, Out out) {
        if (f.speed >= AIRBORNE) { jumped = null; return; }
        if (ground == null) { accept(f, home, out); return; }
        if (f.t <= ground.t || (jumped != null && f.t <= jumped.t)) return;

        if (jumped != null) {
            double hours = (f.t - jumped.t) / (double) HOUR;
            double moved = jumped.km(f);
            boolean together = moved < 2 || moved / hours < DRIVING;
            if (together && isJump(ground, f)) {
                if (f.t - jumped.t < CONFIRM_MS) { out.checkSoon(); return; }
                Fix from = ground, first = jumped;
                jumped = null;
                Airport a = origin(from), b = destination(first, f);
                if (a != null && b != null && a != b) {
                    tripOpen = true;
                    homeHits = 0;
                    landed = b.code;
                    out.flew(a, b, from.t, first.t);
                }
                accept(first, home, out);
                accept(f, home, out);
                return;
            }
            jumped = null; // it was a stray, or we are still moving at flying speed
        }
        if (isJump(ground, f)) {
            jumped = f;
            out.checkSoon();
            return;
        }
        accept(f, home, out);
    }

    private boolean isJump(Fix a, Fix b) {
        double km = a.km(b);
        if (km < MIN_FLIGHT_KM) return false;
        if (km / ((b.t - a.t) / (double) HOUR) >= FASTER_THAN_DRIVING) return true;
        // Short hops and long delays average out slow. Airport to airport with no fix
        // in between still means a flight: a drive would have been seen on the way.
        Airport x = airports.at(a), y = airports.at(b);
        return x != null && y != null && x != y;
    }

    private Airport origin(Fix f) {
        Airport a = airports.at(f);
        if (a != null) return a;
        if (airport != null && f.t - airportT < 6 * HOUR && airports.get(airport).km(f) < 60) {
            return airports.get(airport);
        }
        return nearby(f);
    }

    private Airport destination(Fix first, Fix second) {
        Airport a = airports.at(first);
        if (a == null) a = airports.at(second);
        return a != null ? a : nearby(first);
    }

    /** Best guess when the phone was never seen at the airport itself. */
    private Airport nearby(Fix f) {
        Airport a = airports.nearest(f, 60, true);
        return a != null ? a : airports.nearest(f, 100, false);
    }

    private void accept(Fix f, Fix home, Out out) {
        ground = f;
        Airport a = airports.at(f);
        if (a != null) { airport = a.code; airportT = f.t; }
        if (landed != null && airports.get(landed).km(f) > 10) {
            landed = null;
            out.leftAirport();
        }
        if (tripOpen && home != null && home.km(f) <= HOME_KM) {
            if (++homeHits >= 2) {
                tripOpen = false;
                homeHits = 0;
                landed = null;
                out.home(f.t);
            }
        } else {
            homeHits = 0;
        }
    }

    // ── Saved between runs, since Android stops the app in between ──

    Properties save() {
        Properties p = new Properties();
        put(p, "ground", ground);
        put(p, "jumped", jumped);
        if (airport != null) { p.setProperty("airport", airport); p.setProperty("airportT", "" + airportT); }
        if (landed != null) p.setProperty("landed", landed);
        p.setProperty("tripOpen", "" + tripOpen);
        p.setProperty("homeHits", "" + homeHits);
        return p;
    }

    void load(Properties p) {
        ground = fix(p, "ground");
        jumped = fix(p, "jumped");
        airport = known(p.getProperty("airport"));
        airportT = Long.parseLong(p.getProperty("airportT", "0"));
        landed = known(p.getProperty("landed"));
        tripOpen = Boolean.parseBoolean(p.getProperty("tripOpen"));
        homeHits = Integer.parseInt(p.getProperty("homeHits", "0"));
    }

    void closeTrip() { tripOpen = false; landed = null; homeHits = 0; }

    private String known(String code) { return code != null && airports.get(code) != null ? code : null; }

    private static void put(Properties p, String k, Fix f) {
        if (f != null) p.setProperty(k, f.t + "," + f.lat + "," + f.lon);
    }

    private static Fix fix(Properties p, String k) {
        String v = p.getProperty(k);
        if (v == null) return null;
        String[] a = v.split(",");
        return new Fix(Long.parseLong(a[0]), Double.parseDouble(a[1]), Double.parseDouble(a[2]), 0);
    }
}
