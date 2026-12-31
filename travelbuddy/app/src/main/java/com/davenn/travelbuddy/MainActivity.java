package com.davenn.travelbuddy;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;

public final class MainActivity extends Activity {
    private LinearLayout col;
    private Db db;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        db = Db.get(this);
        ScrollView scroll = new ScrollView(this);
        Ui.fitScreen(scroll);
        col = Ui.column(this, 20);
        scroll.addView(col);
        setContentView(scroll);
    }

    @Override protected void onResume() {
        super.onResume();
        render();
        WatchJob.start(this);
        if (WatchJob.allowed(this)) {
            background(() -> {
                if (Tracker.onLocation(getApplicationContext(), WatchJob.locate(this, new CancellationSignal()))) {
                    WatchJob.soon(this, 5);
                }
                Tracker.online(getApplicationContext());
            });
        }
    }

    private void background(Runnable r) {
        new Thread(() -> {
            r.run();
            runOnUiThread(() -> { if (!isDestroyed()) render(); });
        }).start();
    }

    private boolean has(String p) { return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    private void render() {
        col.removeAllViews();
        Ui.text(this, col, "Travel Buddy", 28, Ui.TEXT);
        setup();
        List<Db.Trip> trips = db.trips("deleted = 0");
        for (Db.Trip t : trips) {
            LinearLayout card = Ui.card(this, col);
            Ui.text(this, card, t.name, 20, Ui.TEXT);
            Ui.text(this, card, dates(t), 15, Ui.MUTED);
            StringBuilder sb = new StringBuilder();
            for (Db.Flight f : db.flights("trip = ?", t.id)) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(f.from).append(" → ").append(f.to);
                if (!f.number.isEmpty()) sb.append("   ").append(f.number);
                else if (f.status.equals("choose")) sb.append("   Which flight? Tap to choose");
            }
            Ui.text(this, card, sb.toString(), 16, Ui.TEXT);
            card.setOnClickListener(v -> startActivity(new Intent(this, TripActivity.class).putExtra("trip", t.id)));
        }
        if (trips.isEmpty()) {
            LinearLayout card = Ui.card(this, col);
            Ui.text(this, card, "No trips yet", 18, Ui.TEXT);
            Ui.text(this, card, "Your next flight will show up here a few minutes after you land.", 15, Ui.MUTED);
        }
        LinearLayout more = Ui.card(this, col);
        Ui.button(this, more, "Map and yearly stats", v ->
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://davenn.com/travelbuddy.html"))));
        if (db.home() != null) Ui.button(this, more, "Change home", v -> askHome());
        if (db.meta("token", null) != null) Ui.button(this, more, "Sign out of davenn.com", v -> signOut());
        if (!db.meta("fa_key", "").isEmpty()) Ui.button(this, more, "Change FlightAware key", v -> askKey());
        String status = "";
        if (db.meta("sync_status", null) != null) status += "davenn.com: " + db.meta("sync_status", "") + "\n";
        if (db.meta("fa_status", null) != null) status += "Flight lookup: " + db.meta("fa_status", "") + "\n";
        List<Fix> last = db.fixes(System.currentTimeMillis() - 86_400_000, Long.MAX_VALUE);
        status += last.isEmpty() ? "No location checked in the last day" : "Last location check: "
                + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(last.get(last.size() - 1).t));
        Ui.text(this, more, status, 14, Ui.MUTED);
    }

    /** Whatever is still missing, one step at a time. */
    private void setup() {
        String title, why, button;
        Runnable go;
        if (!has(Manifest.permission.ACCESS_FINE_LOCATION)) {
            title = "Allow location";
            why = "Travel Buddy checks where the phone is about every 15 minutes, even when the app is closed, to notice "
                    + "that you flew. Locations stay on this phone. Only flights, trips and drive totals go to your davenn.com account.";
            button = "Allow location";
            go = () -> requestPermissions(new String[] {Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
        } else if (!has(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) {
            title = "Allow location all the time";
            why = "On the next screen, choose \"Allow all the time\". Without it, flights are only noticed while the app is open.";
            button = "Open the setting";
            go = () -> requestPermissions(new String[] {Manifest.permission.ACCESS_BACKGROUND_LOCATION}, 2);
        } else if (Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS)
                && db.meta("asked_notify", null) == null) {
            title = "Allow notifications";
            why = "So it can ask \"Final destination\" or \"Connection\" when you land.";
            button = "Allow notifications";
            go = () -> {
                db.setMeta("asked_notify", "1");
                requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 3);
            };
        } else if (db.home() == null) {
            title = "Where is home?";
            why = "A trip ends when you are back there.";
            button = "Set home";
            go = this::askHome;
        } else if (db.meta("token", null) == null) {
            title = "Sign in to davenn.com";
            why = "Use your Flight Tracker account, so new trips join the flights you already logged.";
            button = "Sign in";
            go = this::askSignIn;
        } else if (db.meta("fa_key", "").isEmpty()) {
            title = "Get flight numbers";
            why = "FlightAware can tell which flight you were on, usually within the hour. It needs a free personal key. "
                    + "Trips are logged without it too.";
            button = "Add FlightAware key";
            go = this::askKey;
        } else {
            return;
        }
        LinearLayout card = Ui.card(this, col);
        Ui.text(this, card, title, 18, Ui.ACCENT);
        Ui.text(this, card, why, 15, Ui.TEXT);
        Ui.button(this, card, button, v -> go.run());
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        boolean denied = r.length > 0 && r[0] != PackageManager.PERMISSION_GRANTED;
        if (denied && code < 3 && !shouldShowRequestPermissionRationale(p[0])) {
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
            toast("Choose Permissions, then Location");
        }
    }

    private EditText field(LinearLayout parent, String hint, boolean secret) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine();
        e.setInputType(secret ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        parent.addView(e);
        return e;
    }

    private void askHome() {
        LinearLayout l = Ui.column(this, 20);
        EditText e = field(l, "Address or city", false);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        new AlertDialog.Builder(this).setTitle("Where is home?")
                .setMessage("Kept on this phone. Type an address or city, or use where you are now.").setView(l)
                .setPositiveButton("Save", (d, w) -> {
                    String q = e.getText().toString().trim();
                    if (!q.isEmpty()) background(() -> findHome(q));
                })
                .setNeutralButton("I'm home now", (d, w) -> background(() -> {
                    Location at = WatchJob.locate(this, new CancellationSignal());
                    if (at == null) toast("Could not get a location. Try again.");
                    else db.setMeta("home", at.getLatitude() + "," + at.getLongitude());
                }))
                .setNegativeButton("Cancel", null).show();
    }

    private void findHome(String q) {
        try {
            List<Address> a = new Geocoder(this).getFromLocationName(q, 1);
            if (a == null || a.isEmpty()) { toast("Could not find that place"); return; }
            db.setMeta("home", a.get(0).getLatitude() + "," + a.get(0).getLongitude());
            toast("Home set to " + a.get(0).getAddressLine(0));
        } catch (IOException e) {
            toast("No connection. Try again.");
        }
    }

    private void askSignIn() {
        LinearLayout l = Ui.column(this, 20);
        EditText user = field(l, "Username", false), pass = field(l, "Password", true);
        new AlertDialog.Builder(this).setTitle("Sign in to davenn.com").setView(l)
                .setPositiveButton("Sign in", (d, w) -> {
                    String u = user.getText().toString().trim(), p = pass.getText().toString();
                    background(() -> {
                        try {
                            JSONObject r = Net.davenn("ft_login", null, new JSONObject().put("username", u).put("password", p));
                            db.setMeta("token", r.getString("token"));
                            db.setMeta("sync_status", null);
                            Tracker.sync(getApplicationContext());
                        } catch (IOException | JSONException e) {
                            toast(e.getMessage() == null ? "Could not sign in" : e.getMessage());
                        }
                    });
                }).setNegativeButton("Cancel", null).show();
    }

    private void signOut() {
        String token = db.meta("token", null);
        db.setMeta("token", null);
        background(() -> {
            try { Net.davenn("ft_logout", token, new JSONObject()); } catch (IOException ignored) { }
        });
    }

    private void askKey() {
        LinearLayout l = Ui.column(this, 20);
        EditText key = field(l, "API key", true);
        new AlertDialog.Builder(this).setTitle("FlightAware key")
                .setMessage("Make a Personal AeroAPI account at flightaware.com/aeroapi, create a key, and paste it here. "
                        + "It stays on this phone. The app stops at $4 of lookups a month, under FlightAware's $5 free amount.")
                .setView(l)
                .setPositiveButton("Save", (d, w) -> {
                    String k = key.getText().toString().trim();
                    if (k.isEmpty()) return;
                    db.setMeta("fa_key", k);
                    db.setMeta("fa_status", null);
                    db.lookUpNow();
                    background(() -> Tracker.online(getApplicationContext()));
                }).setNegativeButton("Cancel", null).show();
    }

    private void toast(String s) { runOnUiThread(() -> Toast.makeText(this, s, Toast.LENGTH_LONG).show()); }

    static String dates(Db.Trip t) {
        DateFormat f = DateFormat.getDateInstance(DateFormat.MEDIUM);
        return f.format(new Date(t.start)) + (t.end > 0 ? " to " + f.format(new Date(t.end)) : ", still travelling");
    }
}
