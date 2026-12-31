package com.davenn.wifichat;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Keeps the chat running for everyone else while this phone is locked or in another app. */
public final class ChatService extends Service {
    static final String STOP = "com.davenn.wifichat.STOP";
    /** The port the chat is on, 0 while it is not running, -1 if it could not start. */
    static volatile int port = 0;

    private ChatServer server;
    private PowerManager.WakeLock awake;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && STOP.equals(i.getAction())) { stopSelf(); return START_NOT_STICKY; }
        Notification n = notification();
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        else startForeground(1, n);
        if (server == null) {
            try {
                server = new ChatServer(page());
                port = server.start(8080);
                awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wifichat:server");
                awake.acquire();
            } catch (IOException e) { server = null; port = -1; stopSelf(); }
        }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        if (server != null) { server.stop(); port = 0; }
        if (awake != null && awake.isHeld()) awake.release();
        super.onDestroy();
    }

    private byte[] page() throws IOException {
        try (InputStream in = getAssets().open("chat.html")) {
            ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] buf = new byte[8192];
            for (int r; (r = in.read(buf)) > 0; ) b.write(buf, 0, r);
            return b.toByteArray();
        }
    }

    private Notification notification() {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("chat", "Chat running", NotificationManager.IMPORTANCE_LOW));
            b = new Notification.Builder(this, "chat");
        } else b = new Notification.Builder(this);
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, ChatService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return b.setSmallIcon(R.drawable.ic_note).setContentTitle("Wi-Fi Chat is running").setContentText("Others can join while this is on.")
            .setContentIntent(open).setOngoing(true)
            .addAction(new Notification.Action.Builder(null, "Stop chat", stop).build()).build();
    }
}
