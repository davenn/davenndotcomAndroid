package com.davenn.travelbuddy;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Everything the app remembers. Locations stay here and are deleted after a while. */
final class Db extends SQLiteOpenHelper {
    static final class Trip {
        String id, name;
        long start, end; // ms; end is 0 while the trip is open
        boolean dirty, deleted;
    }

    static final class Flight {
        /** waiting: not looked up yet. choose: more than one fits. unknown: gave up. done: settled. */
        String id, trip, from, to, number = "", airline = "", status = "waiting", options = "";
        long lastSeen, firstSeen; // ms, the window the phone saw
        long departed, arrived;   // ms, from the flight data; 0 until matched
        long nextTry;
        int tries;
        String answer = "";       // final, connection or empty
    }

    static final class Leg {
        long id;
        String trip, from, to; // from or to is empty while the place at (lat, lon) has no name
        long t;
        double km, lat, lon;
    }

    private static Db instance;

    static synchronized Db get(Context c) {
        if (instance == null) instance = new Db(c.getApplicationContext());
        return instance;
    }

    private Db(Context c) { super(c, "travelbuddy.db", null, 1); }

    @Override public void onCreate(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE meta (k TEXT PRIMARY KEY, v TEXT)");
        d.execSQL("CREATE TABLE fix (t INTEGER PRIMARY KEY, lat REAL, lon REAL, speed REAL)");
        d.execSQL("CREATE TABLE trip (id TEXT PRIMARY KEY, name TEXT, start INTEGER, end INTEGER, dirty INTEGER, deleted INTEGER)");
        d.execSQL("CREATE TABLE flight (id TEXT PRIMARY KEY, trip TEXT, from_code TEXT, to_code TEXT, last_seen INTEGER, "
                + "first_seen INTEGER, departed INTEGER, arrived INTEGER, number TEXT, airline TEXT, status TEXT, "
                + "options TEXT, next_try INTEGER, tries INTEGER, answer TEXT)");
        d.execSQL("CREATE TABLE leg (id INTEGER PRIMARY KEY, trip TEXT, from_label TEXT, to_label TEXT, t INTEGER, "
                + "km REAL, lat REAL, lon REAL)");
    }

    @Override public void onUpgrade(SQLiteDatabase d, int from, int to) {}

    String meta(String k, String otherwise) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT v FROM meta WHERE k = ?", new String[] {k})) {
            return c.moveToFirst() ? c.getString(0) : otherwise;
        }
    }

    void setMeta(String k, String v) {
        if (v == null) { getWritableDatabase().delete("meta", "k = ?", new String[] {k}); return; }
        ContentValues x = new ContentValues();
        x.put("k", k); x.put("v", v);
        getWritableDatabase().replace("meta", null, x);
    }

    Fix home() {
        String v = meta("home", null);
        if (v == null) return null;
        String[] a = v.split(",");
        return new Fix(0, Double.parseDouble(a[0]), Double.parseDouble(a[1]), 0);
    }

    void add(Fix f) {
        ContentValues x = new ContentValues();
        x.put("t", f.t); x.put("lat", f.lat); x.put("lon", f.lon); x.put("speed", f.speed);
        getWritableDatabase().insertWithOnConflict("fix", null, x, SQLiteDatabase.CONFLICT_IGNORE);
    }

    List<Fix> fixes(long from, long to) {
        List<Fix> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT t, lat, lon, speed FROM fix WHERE t >= ? AND t <= ? AND speed < 60 ORDER BY t",
                new String[] {"" + from, "" + to})) {
            while (c.moveToNext()) out.add(new Fix(c.getLong(0), c.getDouble(1), c.getDouble(2), c.getFloat(3)));
        }
        return out;
    }

    /** Locations are only needed until their trip is worked out. */
    void prune(long before) { getWritableDatabase().delete("fix", "t < ?", new String[] {"" + before}); }

    List<Trip> trips(String where, String... args) {
        List<Trip> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, name, start, end, dirty, deleted FROM trip WHERE " + where + " ORDER BY start DESC", args)) {
            while (c.moveToNext()) {
                Trip t = new Trip();
                t.id = c.getString(0); t.name = c.getString(1); t.start = c.getLong(2); t.end = c.getLong(3);
                t.dirty = c.getInt(4) == 1; t.deleted = c.getInt(5) == 1;
                out.add(t);
            }
        }
        return out;
    }

    Trip openTrip() {
        List<Trip> t = trips("end = 0 AND deleted = 0");
        return t.isEmpty() ? null : t.get(0);
    }

    void save(Trip t) {
        if (t.id == null) t.id = UUID.randomUUID().toString();
        ContentValues x = new ContentValues();
        x.put("id", t.id); x.put("name", t.name); x.put("start", t.start); x.put("end", t.end);
        x.put("dirty", t.dirty ? 1 : 0); x.put("deleted", t.deleted ? 1 : 0);
        getWritableDatabase().replace("trip", null, x);
    }

    void touch(String trip) {
        getWritableDatabase().execSQL("UPDATE trip SET dirty = 1 WHERE id = ?", new Object[] {trip});
    }

    List<Flight> flights(String where, String... args) {
        List<Flight> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id, trip, from_code, to_code, last_seen, first_seen, "
                + "departed, arrived, number, airline, status, options, next_try, tries, answer FROM flight WHERE "
                + where + " ORDER BY last_seen", args)) {
            while (c.moveToNext()) {
                Flight f = new Flight();
                f.id = c.getString(0); f.trip = c.getString(1); f.from = c.getString(2); f.to = c.getString(3);
                f.lastSeen = c.getLong(4); f.firstSeen = c.getLong(5); f.departed = c.getLong(6); f.arrived = c.getLong(7);
                f.number = c.getString(8); f.airline = c.getString(9); f.status = c.getString(10);
                f.options = c.getString(11); f.nextTry = c.getLong(12); f.tries = c.getInt(13); f.answer = c.getString(14);
                out.add(f);
            }
        }
        return out;
    }

    Flight flight(String id) {
        List<Flight> f = flights("id = ?", id);
        return f.isEmpty() ? null : f.get(0);
    }

    void save(Flight f) {
        if (f.id == null) f.id = UUID.randomUUID().toString();
        ContentValues x = new ContentValues();
        x.put("id", f.id); x.put("trip", f.trip); x.put("from_code", f.from); x.put("to_code", f.to);
        x.put("last_seen", f.lastSeen); x.put("first_seen", f.firstSeen);
        x.put("departed", f.departed); x.put("arrived", f.arrived);
        x.put("number", f.number); x.put("airline", f.airline); x.put("status", f.status); x.put("options", f.options);
        x.put("next_try", f.nextTry); x.put("tries", f.tries); x.put("answer", f.answer);
        getWritableDatabase().replace("flight", null, x);
        touch(f.trip);
    }

    void lookUpAfter(long t) {
        getWritableDatabase().execSQL("UPDATE flight SET next_try = ? WHERE status = 'waiting' AND next_try <= ?",
                new Object[] {t, t});
    }

    /** Try every flight without a number again now, for when a key has just been added. */
    void lookUpNow() {
        getWritableDatabase().execSQL("UPDATE flight SET status = 'waiting', next_try = 0, tries = 0 "
                + "WHERE status IN ('waiting', 'unknown')");
    }

    void delete(Flight f) {
        getWritableDatabase().delete("flight", "id = ?", new String[] {f.id});
        touch(f.trip);
    }

    List<Leg> legs(String where, String... args) {
        List<Leg> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, trip, from_label, to_label, t, km, lat, lon FROM leg WHERE " + where + " ORDER BY t", args)) {
            while (c.moveToNext()) {
                Leg l = new Leg();
                l.id = c.getLong(0); l.trip = c.getString(1); l.from = c.getString(2); l.to = c.getString(3);
                l.t = c.getLong(4); l.km = c.getDouble(5); l.lat = c.getDouble(6); l.lon = c.getDouble(7);
                out.add(l);
            }
        }
        return out;
    }

    void add(String trip, List<Drives.Drive> drives) {
        for (Drives.Drive d : drives) {
            ContentValues x = new ContentValues();
            x.put("trip", trip); x.put("from_label", d.from == null ? "" : d.from); x.put("to_label", d.to == null ? "" : d.to);
            x.put("t", d.t); x.put("km", d.km); x.put("lat", d.lat); x.put("lon", d.lon);
            getWritableDatabase().insert("leg", null, x);
        }
        if (!drives.isEmpty()) touch(trip);
    }

    /** Names the place on a drive and forgets its exact position. */
    void name(Leg l, String place) {
        ContentValues x = new ContentValues();
        x.put(l.from.isEmpty() ? "from_label" : "to_label", place);
        x.put("lat", 0); x.put("lon", 0);
        getWritableDatabase().update("leg", x, "id = ?", new String[] {"" + l.id});
        touch(l.trip);
    }

    void purge(Trip t) {
        String[] a = {t.id};
        getWritableDatabase().delete("leg", "trip = ?", a);
        getWritableDatabase().delete("flight", "trip = ?", a);
        getWritableDatabase().delete("trip", "id = ?", a);
    }
}
