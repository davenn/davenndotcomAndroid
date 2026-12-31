package com.davenn.travelbuddy;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Airports with scheduled flights, read from assets/airports.txt. */
final class Airports {
    static final class Airport {
        final String code, icao, city, country, zone;
        final double lat, lon;
        final boolean large;

        Airport(String[] f) {
            code = f[0]; icao = f[1]; city = f[2]; country = f[3];
            lat = Double.parseDouble(f[4]); lon = Double.parseDouble(f[5]);
            zone = f[6]; large = f[7].equals("L");
        }

        double km(Fix f) { return f.km(lat, lon); }

        /** Close enough that the phone is at the airport, not just in its city. */
        boolean contains(Fix f) { return km(f) <= (large ? 6 : 4); }
    }

    private final Map<String, Airport> byCode = new LinkedHashMap<>();

    Airports(InputStream in) throws IOException {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] f = line.split("\\|");
                if (f.length == 8) byCode.put(f[0], new Airport(f));
            }
        }
    }

    Airport get(String code) { return byCode.get(code); }

    /** The airport this fix is at, or null. */
    Airport at(Fix f) {
        Airport a = nearest(f, 10, false);
        return a != null && a.contains(f) ? a : null;
    }

    Airport nearest(Fix f, double maxKm, boolean largeOnly) {
        Airport best = null;
        double bestKm = maxKm;
        for (Airport a : byCode.values()) {
            if (largeOnly && !a.large) continue;
            if (Math.abs(a.lat - f.lat) * 111 > bestKm) continue;
            double d = a.km(f);
            if (d <= bestKm) { best = a; bestKm = d; }
        }
        return best;
    }
}
