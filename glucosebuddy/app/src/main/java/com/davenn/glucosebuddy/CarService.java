package com.davenn.glucosebuddy;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.browse.MediaBrowser.MediaItem;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.service.media.MediaBrowserService;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * What Android Auto shows. To the car this is a media app whose one item is the reading. It never
 * plays anything or asks for audio focus. It runs only while something is connected to it.
 */
public class CarService extends MediaBrowserService {
    private static final String ROOT = "root", NOW = "now", READING = "reading";
    private static final long EVERY = 60_000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private MediaSession session;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refresh();
            main.postDelayed(this, EVERY);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        session = new MediaSession(this, "GlucoseBuddy");
        session.setFlags(MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { refresh(); }
            @Override public void onPlayFromMediaId(String id, Bundle extras) { refresh(); }
        });
        setSessionToken(session.getSessionToken());
        show();
        main.post(tick);
    }

    @Override public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        net.shutdownNow();
        session.release();
        super.onDestroy();
    }

    /** Health data, so only Android Auto, the system and this app may connect. */
    @Override public BrowserRoot onGetRoot(String client, int uid, Bundle hints) {
        if (uid != Process.SYSTEM_UID && uid != Process.myUid()) {
            String[] names = getPackageManager().getPackagesForUid(uid);
            if (names == null || !Arrays.asList(names).contains("com.google.android.projection.gearhead")) return null;
        }
        return new BrowserRoot(ROOT, null);
    }

    @Override public void onLoadChildren(String parent, Result<List<MediaItem>> result) {
        List<MediaItem> out = new ArrayList<>();
        if (ROOT.equals(parent)) {
            // Android Auto turns what is directly under the root into tabs, so the reading sits one level down.
            out.add(new MediaItem(new MediaDescription.Builder().setMediaId(NOW).setTitle("Glucose").build(), MediaItem.FLAG_BROWSABLE));
        } else if (NOW.equals(parent)) {
            out.add(new MediaItem(new MediaDescription.Builder().setMediaId(READING)
                    .setTitle(big()).setSubtitle(small()).setIconBitmap(picture(256)).build(), MediaItem.FLAG_PLAYABLE));
        }
        result.sendResult(out);
    }

    private void refresh() {
        if (net.isShutdown()) return;
        net.execute(new Runnable() {
            @Override public void run() {
                Api.refresh(CarService.this);
                main.post(new Runnable() { @Override public void run() { show(); } });
            }
        });
    }

    private void show() {
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, READING)
                .putString(MediaMetadata.METADATA_KEY_TITLE, big())
                .putString(MediaMetadata.METADATA_KEY_ARTIST, small())
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, picture(512)).build());
        // Paused, with Play meaning "check again".
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PLAY_FROM_MEDIA_ID)
                .setState(PlaybackState.STATE_PAUSED, 0, 0f).build());
        notifyChildrenChanged(NOW);
    }

    private static String big() {
        Reading r = Api.last();
        return r == null ? "---" : r.big(System.currentTimeMillis());
    }

    private static String small() {
        Reading r = Api.last();
        String p = Api.problem();
        if (r == null) return p == null ? "Checking" : p;
        String s = r.small(System.currentTimeMillis());
        return p == null ? s : s + ". " + p;
    }

    private static Bitmap picture(int size) {
        Reading r = Api.last();
        long now = System.currentTimeMillis();
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(0xFF0A0A0A);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(r == null ? Reading.GREY : r.color(now));
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        String[] lines = big().split(" ");
        p.setTextSize(size * .44f);
        c.drawText(lines[0], size / 2f, size * (lines.length > 1 ? .5f : .65f), p);
        if (lines.length > 1) { p.setTextSize(size * .36f); c.drawText(lines[1], size / 2f, size * .88f, p); }
        return b;
    }
}
