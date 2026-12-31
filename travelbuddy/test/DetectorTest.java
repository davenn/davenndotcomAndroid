package com.davenn.travelbuddy;

import com.davenn.travelbuddy.Airports.Airport;

import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** Plays made-up journeys through the detector. Run with test/run.sh. */
public final class DetectorTest {
    static Airports airports;
    static final double[] HOME = {43.073, -89.401}, CHINO = {34.757, -112.454};
    static final long MIN = 60_000, H = 60 * MIN;
    static int failed;

    static final class Sim implements Detector.Out {
        Detector d = new Detector(airports);
        final Fix home = new Fix(0, HOME[0], HOME[1], 0);
        final List<String> log = new ArrayList<>();
        final List<Fix> fixes = new ArrayList<>();
        final Random rnd = new Random(7);
        long t = 1_798_000_000_000L;
        double lat = HOME[0], lon = HOME[1];
        boolean soon;

        void fix(double la, double lo, float speed) {
            Fix f = new Fix(t, la + rnd.nextGaussian() * .002, lo + rnd.nextGaussian() * .002, speed);
            fixes.add(f);
            Detector fresh = new Detector(airports); // as if Android had stopped the app
            fresh.load(d.save());
            d = fresh;
            soon = false;
            d.onFix(f, home, this);
        }
        void stay(long ms) { for (long end = t + ms; t < end; t += 15 * MIN) fix(lat, lon, 0); }
        void drive(double[] to, double kmh) {
            double la = lat, lo = lon, km = Fix.km(la, lo, to[0], to[1]);
            long total = (long) (km / kmh * H), start = t;
            for (; t < start + total; t += 15 * MIN) {
                double p = (t - start) / (double) total;
                fix(la + (to[0] - la) * p, lo + (to[1] - lo) * p, (float) (kmh / 3.6));
            }
            lat = to[0]; lon = to[1];
        }
        void drive(String code, double kmh) { drive(at(code), kmh); }
        /** Silent in the air, as in airplane mode. */
        void fly(String to, long ms) {
            t += ms; lat = at(to)[0]; lon = at(to)[1];
            fix(lat, lon, 0);
            if (soon) { t += 5 * MIN; fix(lat, lon, 0); }
        }
        @Override public void flew(Airport a, Airport b, long s, long e) { log.add(a.code + ">" + b.code); }
        @Override public void leftAirport() { log.add("final"); }
        @Override public void home(long t) { log.add("home"); }
        @Override public void checkSoon() { soon = true; }
    }

    static double[] at(String c) { Airport a = airports.get(c); return new double[] {a.lat + .008, a.lon + .008}; }

    static void check(String name, Object want, Object got) {
        boolean ok = want.equals(got);
        if (!ok) failed++;
        System.out.println((ok ? "ok    " : "FAIL  ") + name + (ok ? "" : "\n      want " + want + "\n      got  " + got));
    }

    public static void main(String[] args) throws Exception {
        airports = new Airports(new FileInputStream(args[0]));

        Sim s = new Sim();
        s.stay(3 * H); s.drive("MSN", 40); s.stay(H); s.fly("DEN", 3 * H); s.stay(H); s.fly("PHX", 2 * H + 30 * MIN);
        s.stay(30 * MIN); s.drive(CHINO, 90); s.stay(60 * H); s.drive("PHX", 90); s.stay(90 * MIN);
        s.fly("MSN", 4 * H); s.stay(20 * MIN); s.drive(HOME, 40); s.stay(5 * H);
        check("connection out, direct back", Arrays.asList("MSN>DEN", "DEN>PHX", "final", "PHX>MSN", "home"), s.log);

        s = new Sim();
        s.stay(2 * H); s.drive("ORD", 95); s.stay(2 * H); s.fly("PHX", 4 * H); s.stay(30 * MIN); s.drive(CHINO, 90);
        s.stay(30 * H); s.drive("PHX", 90); s.stay(H); s.fly("ORD", 4 * H); s.stay(30 * MIN); s.drive(HOME, 95); s.stay(H);
        check("drive to another airport", Arrays.asList("ORD>PHX", "final", "PHX>ORD", "final", "home"), s.log);

        s = new Sim();
        s.stay(H); s.drive("MSN", 40); s.stay(2 * H); s.fly("ORD", 3 * H); s.stay(H);
        check("short hop with a long delay", Arrays.asList("MSN>ORD"), s.log);

        s = new Sim();
        s.stay(H); s.drive("MSN", 40); s.stay(H); s.drive(HOME, 40); s.stay(24 * H);
        s.drive("ORD", 100); s.stay(H); s.drive(HOME, 100); s.stay(H);
        check("airport pickups are not flights", new ArrayList<String>(), s.log);

        s = new Sim();
        s.stay(H); s.t += 9 * H; s.lat = 39.10; s.lon = -94.58; s.stay(5 * H);
        check("long drive with the phone off", new ArrayList<String>(), s.log);

        s = new Sim();
        s.stay(H); s.drive("MSN", 40); s.stay(H);
        s.t += H; s.fix(41.2, -95.0, 230); s.t += 20 * MIN; s.fix(40.6, -99.0, 235);     // GPS by the window
        s.t += 20 * MIN; s.fix(40.2, -101.5, 0); s.t += 5 * MIN; s.fix(40.1, -102.3, 0); // Wi-Fi, no speed
        s.fly("DEN", 40 * MIN); s.stay(30 * MIN);
        check("locations seen in the air", Arrays.asList("MSN>DEN"), s.log);

        s = new Sim();
        s.stay(2 * H); s.fix(51.5, -0.12, 0); s.t += 5 * MIN; s.stay(2 * H);
        check("one stray location", new ArrayList<String>(), s.log);

        s = new Sim();
        s.stay(H); s.drive("MSN", 40); s.stay(H); s.t += 5 * H; s.lat = 33.50; s.lon = -112.07;
        s.drive(CHINO, 90); s.stay(H);
        check("phone still off when leaving the airport", Arrays.asList("MSN>PHX", "final"), s.log);

        s = new Sim();
        s.stay(H); s.drive("MKE", 95); s.stay(H); s.fly("AZA", 4 * H); s.stay(30 * MIN);
        check("Mesa is not mistaken for Phoenix", Arrays.asList("MKE>AZA"), s.log);

        s = new Sim();
        s.lat = at("PHX")[0]; s.lon = at("PHX")[1];
        s.stay(20 * MIN); int a = s.fixes.size(); s.drive(CHINO, 90); s.stay(20 * H); s.drive("PHX", 90);
        List<Drives.Drive> d = Drives.between(airports.get("PHX"), airports.get("PHX"), s.fixes);
        double real = Fix.km(at("PHX")[0], at("PHX")[1], CHINO[0], CHINO[1]);
        check("two drives, there and back", 2, d.size());
        check("drive ends and miles", true, "PHX".equals(d.get(0).from) && d.get(0).to == null && "PHX".equals(d.get(1).to)
                && Math.abs(d.get(0).km - real) < 25 && Math.abs(d.get(1).km - real) < 25 && Math.abs(d.get(0).lat - CHINO[0]) < .1);

        List<String> none = new ArrayList<>();
        List<Matcher.Seen> seen = Arrays.asList(
                new Matcher.Seen("WN", "1422", none, 10_000, 16_000),
                new Matcher.Seen("OO", "3301", Arrays.asList("NH7301", "UA5301"), 13_000, 19_500),
                new Matcher.Seen("F9", "77", none, 1_000, 7_000),    // left before the phone did
                new Matcher.Seen("AA", "9", none, 12_000, 0),        // still flying
                new Matcher.Seen(null, null, none, 11_000, 15_000)); // no number
        List<Matcher.Seen> r = Matcher.match(9_800, 17_000, seen);
        check("one flight fits", "1 WN 1422 Southwest", r.size() + " " + r.get(0).number + " " + r.get(0).airline);
        r = Matcher.match(9_800, 20_000, seen);
        check("two fit, so ask", 2, r.size());
        check("waits for a landing time", "true false", Matcher.tooSoon(9_800, 17_000, seen) + " " + Matcher.tooSoon(12_000 + 1_300, 17_000, seen));
        check("regional flight shows the ticket's airline", "UA 5301 United", r.get(1).number + " " + r.get(1).airline);

        if (failed > 0) { System.out.println(failed + " failed"); System.exit(1); }
    }
}
