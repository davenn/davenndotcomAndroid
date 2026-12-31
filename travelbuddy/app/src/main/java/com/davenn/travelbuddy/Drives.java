package com.davenn.travelbuddy;

import com.davenn.travelbuddy.Airports.Airport;

import java.util.ArrayList;
import java.util.List;

/**
 * Works out the driving around flights from the saved fixes. Miles follow the fixes,
 * which are about 15 minutes apart, so they run a little under the real road distance.
 */
final class Drives {
    static final double MIN_KM = 16; // about 10 miles; less is just getting to the airport

    static final class Drive {
        /** An airport code, "Home", or null for the place at (lat, lon), named later. */
        final String from, to;
        final long t;
        final double km, lat, lon;

        Drive(String from, String to, long t, double km, double lat, double lon) {
            this.from = from; this.to = to; this.t = t; this.km = km; this.lat = lat; this.lon = lon;
        }
    }

    private Drives() {}

    static double path(List<Fix> f, int from, int to) {
        double km = 0;
        Fix last = f.isEmpty() ? null : f.get(from);
        for (int i = from + 1; i <= to; i++) {
            double d = last.km(f.get(i));
            if (d < 0.5) continue; // location wobble while parked
            km += d;
            last = f.get(i);
        }
        return km;
    }

    static List<Drive> direct(String from, String to, List<Fix> f) {
        List<Drive> out = new ArrayList<>();
        double km = path(f, 0, f.size() - 1);
        if (km >= MIN_KM) out.add(new Drive(from, to, f.get(0).t, km, 0, 0));
        return out;
    }

    /** Out from one airport to the farthest place visited, then on to the next airport. */
    static List<Drive> between(Airport a, Airport b, List<Fix> f) {
        List<Drive> out = new ArrayList<>();
        int far = -1;
        double farKm = 0;
        for (int i = 0; i < f.size(); i++) {
            double d = Math.min(a.km(f.get(i)), b.km(f.get(i)));
            if (d > farKm) { farKm = d; far = i; }
        }
        if (farKm < MIN_KM) return a == b ? out : direct(a.code, b.code, f);
        Fix p = f.get(far);
        double there = path(f, 0, far), back = path(f, far, f.size() - 1);
        if (there >= MIN_KM) out.add(new Drive(a.code, null, f.get(0).t, there, p.lat, p.lon));
        if (back >= MIN_KM) {
            // Leaving is the last moment the phone was still near that place.
            long left = p.t;
            for (int i = far; i < f.size() && f.get(i).km(p) < 5; i++) left = f.get(i).t;
            out.add(new Drive(null, b.code, left, back, p.lat, p.lon));
        }
        return out;
    }
}
