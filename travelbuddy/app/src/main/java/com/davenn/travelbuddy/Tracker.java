package com.davenn.travelbuddy;

import android.content.Context;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;

import com.davenn.travelbuddy.Airports.Airport;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/** Ties it together: location in, trips out. Every method here is slow; call off the main thread. */
final class Tracker {
    private static final long HOUR = 3_600_000, DAY = 24 * HOUR;
    private static final double NEAR_HOME_KM = 40;
    private static Airports airports;

    private Tracker() {}

    static synchronized Airports airports(Context c) {
        if (airports == null) {
            try {
                airports = new Airports(c.getAssets().open("airports.txt"));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
        return airports;
    }

    /** Feeds one location in. Returns true when another one in a few minutes would help. */
    static synchronized boolean onLocation(Context c, Location l) {
        if (l == null || (l.hasAccuracy() && l.getAccuracy() > 3000) || l.isMock()) return false;
        Db db = Db.get(c);
        Fix f = new Fix(l.getTime(), l.getLatitude(), l.getLongitude(), l.hasSpeed() ? l.getSpeed() : 0);
        if (f.t > System.currentTimeMillis() + HOUR) return false;
        Detector d = detector(c);
        db.add(f);
        boolean[] soon = {false};
        d.onFix(f, db.home(), new Detector.Out() {
            @Override public void flew(Airport a, Airport b, long s, long e) { Tracker.flew(c, a, b, s, e); }
            @Override public void leftAirport() { Tracker.answer(c, null, "final"); }
            @Override public void home(long t) { Tracker.home(c, t); }
            @Override public void checkSoon() { soon[0] = true; }
        });
        save(c, d);
        return soon[0];
    }

    private static Detector detector(Context c) {
        Detector d = new Detector(airports(c));
        String s = Db.get(c).meta("detector", null);
        if (s != null) {
            try {
                Properties p = new Properties();
                p.load(new StringReader(s));
                d.load(p);
            } catch (IOException | RuntimeException e) {
                d = new Detector(airports(c)); // unreadable: start watching afresh
            }
        }
        return d;
    }

    private static void save(Context c, Detector d) {
        StringWriter w = new StringWriter();
        try { d.save().store(w, null); } catch (IOException e) { throw new IllegalStateException(e); }
        Db.get(c).setMeta("detector", w.toString());
    }

    private static void flew(Context c, Airport a, Airport b, long lastSeen, long firstSeen) {
        Db db = Db.get(c);
        Fix home = db.home();
        Db.Trip trip = db.openTrip();
        boolean nearHome = home != null && b.km(home) <= NEAR_HOME_KM;
        if (trip == null) {
            trip = new Db.Trip();
            trip.name = nearHome ? a.city : b.city;
            trip.start = lastSeen;
            db.save(trip);
            // The trip starts when home was left, and the drive to the airport is part of it.
            List<Fix> before = db.fixes(lastSeen - 7 * DAY, lastSeen);
            int left = before.size() - 1;
            while (home != null && left >= 0 && before.get(left).km(home) > Detector.HOME_KM) left--;
            if (home != null && left >= 0) {
                trip.start = before.get(left).t;
                db.add(trip.id, Drives.direct("Home", a.code, before.subList(left, before.size())));
            } else if (home != null && !before.isEmpty()) {
                trip.start = before.get(0).t; // the app was installed part-way through a trip
                db.add(trip.id, Drives.between(a, a, before));
            }
            trip.dirty = true;
            db.save(trip);
        } else {
            List<Db.Flight> all = db.flights("trip = ?", trip.id);
            if (!all.isEmpty()) {
                Db.Flight prev = all.get(all.size() - 1);
                if (prev.answer.isEmpty()) {
                    prev.answer = "connection"; // it took off again without leaving the airport
                    db.save(prev);
                    Notify.cancel(c, prev.id);
                }
                Airport was = airports(c).get(prev.to);
                if (!(prev.answer.equals("connection") && was == a)) {
                    db.add(trip.id, Drives.between(was, a, db.fixes(prev.firstSeen, lastSeen)));
                }
            }
        }
        Db.Flight f = new Db.Flight();
        f.trip = trip.id; f.from = a.code; f.to = b.code;
        f.lastSeen = lastSeen; f.firstSeen = firstSeen;
        if (nearHome) f.answer = "final"; // no point asking
        db.save(f);
        if (!nearHome) {
            nameTrip(c, trip.id);
            Notify.landed(c, f, b.city);
        }
    }

    /** id is the flight, or null for the latest one still waiting for an answer. */
    static synchronized void answer(Context c, String id, String answer) {
        Db db = Db.get(c);
        Db.Flight f = id == null ? null : db.flight(id);
        if (id == null) {
            List<Db.Flight> open = db.flights("answer = ''");
            if (!open.isEmpty()) f = open.get(open.size() - 1);
        }
        if (f == null) return;
        f.answer = answer;
        db.save(f);
        Notify.cancel(c, f.id);
        nameTrip(c, f.trip);
    }

    /** A trip is named for the first place that was not just a connection. */
    private static void nameTrip(Context c, String id) {
        Db db = Db.get(c);
        Fix home = db.home();
        List<Db.Trip> t = db.trips("id = ?", id);
        if (t.isEmpty()) return;
        for (Db.Flight f : db.flights("trip = ?", id)) {
            Airport b = airports(c).get(f.to);
            if (f.answer.equals("connection") || (home != null && b.km(home) <= NEAR_HOME_KM)) continue;
            t.get(0).name = b.city;
            t.get(0).dirty = true;
            db.save(t.get(0));
            return;
        }
    }

    private static void home(Context c, long now) {
        Db db = Db.get(c);
        Db.Trip trip = db.openTrip();
        if (trip == null) return;
        List<Db.Flight> all = db.flights("trip = ?", trip.id);
        if (!all.isEmpty()) {
            Db.Flight last = all.get(all.size() - 1);
            if (last.answer.isEmpty()) {
                last.answer = "final";
                db.save(last);
                Notify.cancel(c, last.id);
            }
            db.add(trip.id, Drives.direct(last.to, "Home", db.fixes(last.firstSeen, now)));
        }
        trip.end = now;
        trip.dirty = true;
        db.save(trip);
        Notify.tripDone(c, trip);
    }

    /** Ends the open trip by hand, for when home was never set or has moved. */
    static synchronized void endTrip(Context c) {
        Detector d = detector(c);
        d.closeTrip();
        save(c, d);
        home(c, System.currentTimeMillis());
    }

    static synchronized void deleteTrip(Context c, Db.Trip t) {
        if (t.end == 0) {
            Detector d = detector(c);
            d.closeTrip();
            save(c, d);
            t.end = System.currentTimeMillis();
        }
        for (Db.Flight f : Db.get(c).flights("trip = ?", t.id)) { Notify.cancel(c, f.id); Notify.cancelChoice(c, f.id); }
        t.deleted = true;
        t.dirty = true;
        Db.get(c).save(t);
    }

    static synchronized void setFlight(Context c, String id, String number, String airline, long dep, long arr) {
        Db.Flight f = Db.get(c).flight(id);
        if (f == null) return;
        f.number = number; f.airline = airline; f.departed = dep; f.arrived = arr;
        f.status = "done"; f.options = "";
        Db.get(c).save(f);
        Notify.cancelChoice(c, f.id);
    }

    // ── Everything that needs the internet. Each part can fail alone and is retried. ──

    static void online(Context c) {
        matchFlights(c);
        namePlaces(c);
        sync(c);
        Db db = Db.get(c);
        Db.Trip open = db.openTrip();
        long keep = System.currentTimeMillis() - 7 * DAY;
        db.prune(open == null ? keep : Math.min(keep, open.start));
    }

    /** FlightAware gives $5 of lookups a month and charges 5 cents a page. Stop well short of that. */
    private static final int MONTHLY_PAGES = 80;

    private static void matchFlights(Context c) {
        Db db = Db.get(c);
        String key = db.meta("fa_key", "");
        long now = System.currentTimeMillis();
        List<Db.Flight> due = db.flights("status = 'waiting' AND next_try <= ?", "" + now);
        if (due.isEmpty() || key.isEmpty()) return;
        synchronized (LOOKUP) {
            for (Db.Flight each : due) {
                Db.Flight f = db.flight(each.id);
                if (f == null || !f.status.equals("waiting") || f.nextTry > now) continue; // another run got here first
                String month = YearMonth.now(ZoneOffset.UTC).toString();
                String[] used = db.meta("fa_used", month + " 0").split(" ");
                int pages = used[0].equals(month) ? Integer.parseInt(used[1]) : 0;
                if (pages + Net.MAX_PAGES > MONTHLY_PAGES) {
                    db.setMeta("fa_status", "Paused until next month to stay free");
                    db.lookUpAfter(now + 12 * HOUR);
                    return;
                }
                Airport a = airports(c).get(f.from), b = airports(c).get(f.to);
                long s = f.lastSeen / 1000, e = f.firstSeen / 1000;
                try {
                    // Starts early because a late flight may be listed by the time it was due out.
                    Net.Flights r = Net.flightAware(a.icao, b.icao, s - 4 * 3600, e + 600, key);
                    db.setMeta("fa_used", month + " " + (pages + r.pages));
                    db.setMeta("fa_status", null);
                    boolean wait = f.tries < 3 && Matcher.tooSoon(s, e, r.list);
                    settle(c, f.id, wait ? new ArrayList<>() : Matcher.match(s, e, r.list), r.complete);
                } catch (IOException x) {
                    db.setMeta("fa_status", message(x));
                    db.lookUpAfter(now + HOUR);
                    return;
                }
            }
        }
    }

    private static final Object LOOKUP = new Object();

    private static synchronized void settle(Context c, String id, List<Matcher.Seen> fit, boolean complete) {
        Db db = Db.get(c);
        Db.Flight f = db.flight(id);
        if (f == null || !f.status.equals("waiting")) return; // changed by hand meanwhile
        if (fit.size() == 1 && complete) {
            Matcher.Seen s = fit.get(0);
            setFlight(c, id, s.number, s.airline, s.off * 1000, s.on * 1000);
            Notify.found(c, db.flight(id));
            return;
        }
        if (!fit.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (Matcher.Seen s : fit) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(s.number).append('|').append(s.airline).append('|').append(s.off).append('|').append(s.on);
            }
            f.options = sb.toString();
            f.status = "choose";
            db.save(f);
            Notify.choose(c, f);
            return;
        }
        // The landing time can take a while to appear. Try again soon, then less and less often.
        long now = System.currentTimeMillis();
        long[] wait = {HOUR / 2, HOUR, 3 * HOUR, 12 * HOUR};
        f.nextTry = now + (f.tries < wait.length ? wait[f.tries] : DAY);
        f.tries++;
        if (now - f.firstSeen > 9 * DAY) f.status = "unknown"; // FlightAware looks back 10 days
        db.save(f);
    }

    private static void namePlaces(Context c) {
        Db db = Db.get(c);
        Geocoder g = new Geocoder(c);
        for (Db.Leg l : db.legs("from_label = '' OR to_label = ''")) {
            try {
                List<Address> a = g.getFromLocation(l.lat, l.lon, 1);
                if (a == null || a.isEmpty()) continue;
                String city = a.get(0).getLocality();
                if (city == null) city = a.get(0).getSubAdminArea();
                if (city == null) city = a.get(0).getAdminArea();
                if (city != null) db.name(l, city);
            } catch (IOException | RuntimeException e) {
                return; // next time
            }
        }
    }

    private static final Object SYNC = new Object();

    static void sync(Context c) {
        Db db = Db.get(c);
        String token = db.meta("token", null);
        if (token == null) return;
        synchronized (SYNC) {
            try {
                for (Db.Trip t : db.trips("dirty = 1")) {
                    JSONObject body;
                    synchronized (Tracker.class) {
                        body = json(c, t);
                        t.dirty = false; // set again if anything changes while this is being sent
                        db.save(t);
                    }
                    try {
                        Net.davenn("ft_sync_trip", token, body);
                    } catch (IOException e) {
                        db.touch(t.id);
                        throw e;
                    }
                    if (t.deleted) db.purge(t);
                }
                db.setMeta("sync_status", null);
            } catch (Net.Denied e) {
                db.setMeta("token", null);
                db.setMeta("sync_status", "Signed out of davenn.com. Sign in again to sync.");
            } catch (IOException e) {
                db.setMeta("sync_status", message(e));
            }
        }
    }

    private static JSONObject json(Context c, Db.Trip t) {
        Db db = Db.get(c);
        try {
            JSONObject o = new JSONObject().put("client_id", t.id).put("name", t.name)
                    .put("started_on", day(t.start, ZoneId.systemDefault()));
            if (t.deleted) return o.put("deleted", true);
            if (t.end > 0) o.put("ended_on", day(t.end, ZoneId.systemDefault()));
            JSONArray flights = new JSONArray(), drives = new JSONArray();
            for (Db.Flight f : db.flights("trip = ?", t.id)) {
                Airport a = airports(c).get(f.from), b = airports(c).get(f.to);
                JSONObject x = new JSONObject().put("client_id", f.id).put("from_code", f.from).put("to_code", f.to)
                        .put("from_city", a.city).put("to_city", b.city).put("flight_date", date(c, f))
                        .put("airline", f.airline).put("flight_number", f.number);
                if (f.departed > 0) x.put("departed_at", f.departed / 1000).put("arrived_at", f.arrived / 1000);
                flights.put(x);
            }
            for (Db.Leg l : db.legs("trip = ?", t.id)) {
                drives.put(new JSONObject().put("from_label", label(l.from)).put("to_label", label(l.to))
                        .put("drive_date", day(l.t, ZoneId.systemDefault())).put("miles", Math.round(l.km * 0.621371)));
            }
            return o.put("flights", flights).put("drives", drives);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    static String label(String s) { return s.isEmpty() ? "Away" : s; }

    /** The date on the ticket: the day it left, on the clock at the airport it left from. */
    static String date(Context c, Db.Flight f) {
        return day(f.departed > 0 ? f.departed : f.lastSeen, ZoneId.of(airports(c).get(f.from).zone));
    }

    private static String day(long ms, ZoneId zone) {
        return Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toString();
    }

    private static String message(IOException e) {
        return e instanceof java.net.UnknownHostException || e.getMessage() == null ? "No connection" : e.getMessage();
    }
}
