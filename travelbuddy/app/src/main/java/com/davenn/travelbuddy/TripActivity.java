package com.davenn.travelbuddy;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentUris;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Size;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One trip: its flights and drives, and the photos taken during it. */
public final class TripActivity extends Activity {
    private static final String PHOTOS = Build.VERSION.SDK_INT >= 33
            ? Manifest.permission.READ_MEDIA_IMAGES : Manifest.permission.READ_EXTERNAL_STORAGE;
    private static final int MAX_SHARE = 500;

    private final ExecutorService loader = Executors.newFixedThreadPool(3);
    private final List<Uri> photos = new ArrayList<>();
    private final Set<Uri> chosen = new HashSet<>();
    private LinearLayout info;
    private Button share;
    private Db db;
    private Db.Trip trip;
    private final Grid grid = new Grid();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        db = Db.get(this);
        LinearLayout page = Ui.column(this, 0);
        android.widget.ScrollView top = new android.widget.ScrollView(this);
        info = Ui.column(this, 14);
        top.addView(info);
        page.addView(top, new LinearLayout.LayoutParams(-1, 0, 1));
        GridView g = new GridView(this);
        g.setNumColumns(3);
        g.setAdapter(grid);
        g.setOnItemClickListener((p, v, i, id) -> {
            Uri u = photos.get(i);
            if (!chosen.remove(u)) chosen.add(u);
            grid.notifyDataSetChanged();
            shareLabel();
        });
        page.addView(g, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout foot = Ui.column(this, 10);
        page.addView(foot);
        share = Ui.go(this, foot, "", v -> {
            if (checkSelfPermission(PHOTOS) != PackageManager.PERMISSION_GRANTED) requestPermissions(new String[] {PHOTOS}, 1);
            else share();
        });
        setContentView(Ui.screen(this, page));
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); photos.clear(); chosen.clear(); }

    @Override protected void onResume() {
        super.onResume();
        render();
        loadPhotos();
    }

    @Override protected void onDestroy() { loader.shutdownNow(); super.onDestroy(); }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) { loadPhotos(); }

    private void render() {
        List<Db.Trip> t = db.trips("id = ? AND deleted = 0", "" + getIntent().getStringExtra("trip"));
        if (t.isEmpty()) { finish(); return; }
        trip = t.get(0);
        info.removeAllViews();
        Ui.text(this, info, trip.name, 26, Ui.TEXT);
        Ui.text(this, info, MainActivity.dates(trip), 14, Ui.MUTED);
        for (Db.Flight f : db.flights("trip = ?", trip.id)) {
            LinearLayout card = Ui.card(this, info);
            Ui.text(this, card, "✈  " + f.from + " → " + f.to, 18, Ui.TEXT);
            String line = f.status.equals("done") ? (f.airline + " " + f.number).trim()
                    : f.status.equals("choose") ? "Which flight was it? Tap to choose"
                    : f.status.equals("unknown") ? "Flight not found. Tap to add it" : db.meta("fa_key", "").isEmpty()
                    ? "Add a FlightAware key to get the flight number" : "Looking up the flight number";
            Ui.text(this, card, Tracker.date(this, f) + "   " + line, 14, Ui.MUTED);
            Ui.tappable(this, card, v -> edit(f));
        }
        for (Db.Leg l : db.legs("trip = ?", trip.id)) {
            Ui.text(this, info, "Drive  " + Tracker.label(l.from) + " → " + Tracker.label(l.to) + ", about "
                    + Math.round(l.km * 0.621371) + " miles", 14, Ui.TEXT);
        }
        if (trip.end == 0) Ui.button(this, info, "End this trip now", v -> run(() -> Tracker.endTrip(this)));
        Ui.button(this, info, "Delete this trip", v -> new AlertDialog.Builder(this).setTitle("Delete this trip?")
                .setMessage("Flights the phone added are removed here and on davenn.com. Your photos are not touched.")
                .setPositiveButton("Delete", (d, w) -> run(() -> Tracker.deleteTrip(this, trip)))
                .setNegativeButton("Cancel", null).show());
        shareLabel();
    }

    private void run(Runnable r) {
        new Thread(() -> {
            r.run();
            WatchJob.soon(this, 0);
            runOnUiThread(() -> { if (!isDestroyed()) render(); });
        }).start();
    }

    private void edit(Db.Flight f) {
        List<String> items = new ArrayList<>();
        String[] options = f.options.isEmpty() ? new String[0] : f.options.split("\n");
        for (String o : options) {
            String[] x = o.split("\\|", -1);
            items.add(x[1] + " " + x[0]);
        }
        items.add("Type the flight number");
        items.add("Final destination");
        items.add("Connection");
        items.add("This was not a flight");
        int n = options.length;
        new AlertDialog.Builder(this).setTitle(f.from + " → " + f.to).setItems(items.toArray(new String[0]), (d, i) -> {
            if (i < n) run(() -> ActionReceiver.choose(this, f.id, options[i]));
            else if (i == n) typeNumber(f);
            else if (i == n + 1) run(() -> Tracker.answer(this, f.id, "final"));
            else if (i == n + 2) run(() -> Tracker.answer(this, f.id, "connection"));
            else run(() -> {
                Notify.cancel(this, f.id);
                Notify.cancelChoice(this, f.id);
                db.delete(f);
                if (db.flights("trip = ?", trip.id).isEmpty()) Tracker.deleteTrip(this, trip);
            });
        }).show();
    }

    private void typeNumber(Db.Flight f) {
        LinearLayout l = Ui.column(this, 20);
        EditText number = new EditText(this), airline = new EditText(this);
        number.setHint("Flight number, like G4 123");
        airline.setHint("Airline");
        number.setText(f.number);
        airline.setText(f.airline);
        l.addView(number);
        l.addView(airline);
        new AlertDialog.Builder(this).setTitle(f.from + " → " + f.to).setView(l).setPositiveButton("Save", (d, w) -> {
            String a = number.getText().toString().trim(), b = airline.getText().toString().trim();
            run(() -> Tracker.setFlight(this, f.id, a, b, f.departed, f.arrived));
        }).setNegativeButton("Cancel", null).show();
    }

    private void shareLabel() {
        boolean ok = checkSelfPermission(PHOTOS) == PackageManager.PERMISSION_GRANTED;
        share.setText(!ok ? "Find photos from this trip" : photos.isEmpty() ? "No photos from this trip yet"
                : "Make an album from " + chosen.size() + " of " + photos.size() + " photos");
        share.setEnabled(!ok || !chosen.isEmpty());
        share.setAlpha(share.isEnabled() ? 1f : .45f);
    }

    /** Camera photos from the trip's dates; near-identical shots are shown but not picked. */
    private void loadPhotos() {
        shareLabel();
        if (trip == null || !photos.isEmpty() || checkSelfPermission(PHOTOS) != PackageManager.PERMISSION_GRANTED) return;
        long from = trip.start, to = trip.end > 0 ? trip.end : System.currentTimeMillis();
        loader.execute(() -> {
            List<Uri> all = new ArrayList<>();
            Set<Uri> best = new HashSet<>();
            long last = 0;
            try (Cursor c = getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    new String[] {MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_TAKEN},
                    MediaStore.Images.Media.DATE_TAKEN + " BETWEEN ? AND ? AND " + MediaStore.Images.Media.RELATIVE_PATH
                            + " LIKE 'DCIM/%' AND " + MediaStore.Images.Media.RELATIVE_PATH + " NOT LIKE '%Screenshots%'",
                    new String[] {"" + from, "" + to}, MediaStore.Images.Media.DATE_TAKEN)) {
                while (c != null && c.moveToNext()) {
                    Uri u = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(0));
                    all.add(u);
                    if (c.getLong(1) - last > 10_000 && best.size() < MAX_SHARE) { best.add(u); last = c.getLong(1); }
                }
            }
            runOnUiThread(() -> {
                photos.clear(); photos.addAll(all);
                chosen.clear(); chosen.addAll(best);
                grid.notifyDataSetChanged();
                shareLabel();
            });
        });
    }

    private void share() {
        ArrayList<Uri> out = new ArrayList<>();
        for (Uri u : photos) if (chosen.contains(u) && out.size() < MAX_SHARE) out.add(u);
        if (out.isEmpty()) return;
        android.content.ClipData clip = android.content.ClipData.newRawUri(null, out.get(0));
        for (int i = 1; i < out.size(); i++) clip.addItem(new android.content.ClipData.Item(out.get(i)));
        Intent i = new Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, out)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(clip);
        Toast.makeText(this, "Pick Google Photos, or anyone you want to share with", Toast.LENGTH_LONG).show();
        startActivity(Intent.createChooser(i, trip.name));
    }

    private final class Grid extends BaseAdapter {
        @Override public int getCount() { return photos.size(); }
        @Override public Object getItem(int i) { return photos.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int i, View old, ViewGroup parent) {
            ImageView v = old instanceof ImageView ? (ImageView) old : new ImageView(TripActivity.this);
            int size = parent.getWidth() / 3;
            v.setLayoutParams(new GridView.LayoutParams(-1, size));
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            int p = Ui.dp(TripActivity.this, 2);
            v.setPadding(p, p, p, p);
            Uri u = photos.get(i);
            boolean on = chosen.contains(u);
            v.setAlpha(on ? 1f : .3f);
            v.setContentDescription("Photo " + (i + 1) + (on ? ", in the album" : ", left out"));
            if (!u.equals(v.getTag())) {
                v.setTag(u);
                v.setImageDrawable(null);
                loader.execute(() -> {
                    try {
                        Bitmap b = getContentResolver().loadThumbnail(u, new Size(320, 320), null);
                        runOnUiThread(() -> { if (u.equals(v.getTag())) v.setImageBitmap(b); });
                    } catch (IOException | RuntimeException ignored) {
                        // Deleted or unreadable: leave the space blank.
                    }
                });
            }
            return v;
        }
    }
}
