package com.davenn.lanbuddy;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.wifi.WifiManager;
import android.os.IBinder;
import android.os.PowerManager;

import java.io.IOException;

/** Keeps the web server and name responder alive while the screen is off. */
public final class HostService extends Service {
    static final String HOST_NAME = "lanbuddy.local";
    static final String ACTION_STOP = "com.davenn.lanbuddy.STOP";
    private static final String CHANNEL = "host";

    // Read by MainActivity on the main thread; written only on the main thread.
    static boolean running;
    static int port;
    static String error;
    static WebServer web;
    static MdnsResponder mdns;

    private PowerManager.WakeLock wakeLock;
    private WifiManager.MulticastLock multicastLock;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        if (running) return START_STICKY;
        error = null;

        wakeLock = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lanbuddy:host");
        wakeLock.acquire();
        multicastLock = ((WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE))
                .createMulticastLock("lanbuddy:mdns");
        multicastLock.acquire();

        try {
            web = new WebServer(HOST_NAME);
            port = web.start(80, 8080, 8081); // 80 normally needs root; try it anyway.
        } catch (IOException e) {
            error = "Web server could not start: " + e.getMessage();
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            mdns = new MdnsResponder(HOST_NAME);
            mdns.start();
        } catch (IOException e) {
            mdns = null;
            error = "Name lookup could not start: " + e.getMessage() + ". The IP address still works.";
        }
        running = true;
        return START_STICKY;
    }

    @Override public void onDestroy() {
        running = false;
        final WebServer w = web;
        final MdnsResponder m = mdns;
        web = null;
        mdns = null;
        // Android forbids network calls on the main thread, and the goodbye message is one.
        new Thread(() -> {
            if (m != null) m.stop();
            if (w != null) w.stop();
        }).start();
        if (multicastLock != null && multicastLock.isHeld()) multicastLock.release();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        super.onDestroy();
    }

    private Notification notification() {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "Host running", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, HostService.class).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setContentTitle("Hosting " + HOST_NAME)
                .setContentText("Guests on your hotspot can connect")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
                .build();
    }
}
