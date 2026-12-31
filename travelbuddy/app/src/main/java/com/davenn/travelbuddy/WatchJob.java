package com.davenn.travelbuddy;

import android.Manifest;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.location.LocationRequest;
import android.os.CancellationSignal;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Wakes about every 15 minutes, takes one location and goes back to sleep. That is as
 * often as Android allows without a permanent notification, and enough for flights.
 */
public final class WatchJob extends JobService {
    private static final int REGULAR = 1, SOON = 2;
    private volatile CancellationSignal cancel;

    static boolean allowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                && c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    static void start(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (allowed(c) && js.getPendingJob(REGULAR) == null) {
            js.schedule(new JobInfo.Builder(REGULAR, new ComponentName(c, WatchJob.class))
                    .setPeriodic(15 * 60_000).setPersisted(true).build());
        }
    }

    static void soon(Context c, int minutes) {
        c.getSystemService(JobScheduler.class).schedule(new JobInfo.Builder(SOON, new ComponentName(c, WatchJob.class))
                .setMinimumLatency(minutes * 60_000L).setOverrideDeadline((minutes + 5) * 60_000L).build());
    }

    @Override public boolean onStartJob(JobParameters p) {
        Context c = getApplicationContext();
        CancellationSignal signal = cancel = new CancellationSignal();
        new Thread(() -> {
            try {
                if (allowed(c)) {
                    listen(c);
                    if (Tracker.onLocation(c, locate(c, signal))) soon(c, 5);
                }
                if (!signal.isCanceled()) Tracker.online(c);
            } finally {
                jobFinished(p, false);
            }
        }).start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters p) {
        cancel.cancel();
        return false;
    }

    /** One fresh location, or null. */
    static Location locate(Context c, CancellationSignal signal) {
        LocationManager lm = c.getSystemService(LocationManager.class);
        String provider = LocationManager.FUSED_PROVIDER;
        if (!lm.hasProvider(provider)) provider = LocationManager.NETWORK_PROVIDER;
        if (!lm.hasProvider(provider)) provider = LocationManager.GPS_PROVIDER;
        CountDownLatch done = new CountDownLatch(1);
        Location[] got = {null};
        try {
            lm.getCurrentLocation(provider, new LocationRequest.Builder(0)
                    .setQuality(LocationRequest.QUALITY_BALANCED_POWER_ACCURACY).setDurationMillis(40_000).build(),
                    signal, Runnable::run, l -> { got[0] = l; done.countDown(); });
            done.await(45, TimeUnit.SECONDS);
        } catch (SecurityException | IllegalArgumentException | InterruptedException e) {
            return null;
        }
        return got[0];
    }

    /** Free extra locations: whenever another app gets one, Android passes it on. */
    private static void listen(Context c) {
        PendingIntent pi = PendingIntent.getBroadcast(c, 0, new Intent("location").setClass(c, ActionReceiver.class),
                PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT); // Android adds the location to it
        try {
            c.getSystemService(LocationManager.class)
                    .requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 5 * 60_000, 500, pi);
        } catch (SecurityException | IllegalArgumentException ignored) {
            // The regular check still works.
        }
    }
}
