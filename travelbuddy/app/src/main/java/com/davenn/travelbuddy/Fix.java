package com.davenn.travelbuddy;

/** Where the phone was at one moment. Kept on the phone only. */
final class Fix {
    final long t;          // milliseconds
    final double lat, lon;
    final float speed;     // metres per second, or 0 when unknown

    Fix(long t, double lat, double lon, float speed) {
        this.t = t; this.lat = lat; this.lon = lon; this.speed = speed;
    }

    double km(double lat2, double lon2) { return km(lat, lon, lat2, lon2); }

    double km(Fix o) { return km(lat, lon, o.lat, o.lon); }

    static double km(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1), dLon = Math.toRadians(lon2 - lon1);
        double a = Math.pow(Math.sin(dLat / 2), 2) + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2)) * Math.pow(Math.sin(dLon / 2), 2);
        return 6371 * 2 * Math.asin(Math.min(1, Math.sqrt(a)));
    }
}
