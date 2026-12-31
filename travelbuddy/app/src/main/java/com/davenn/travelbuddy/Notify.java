package com.davenn.travelbuddy;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

final class Notify {
    private static final String CHANNEL = "trips", CHOICE = "?";

    private Notify() {}

    private static Notification.Builder start(Context c, String trip) {
        c.getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "Flights and trips", NotificationManager.IMPORTANCE_HIGH));
        Intent open = new Intent(c, TripActivity.class).putExtra("trip", trip);
        return new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_plane).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(c, trip.hashCode(), open,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
    }

    private static Notification.Action button(Context c, String text, Intent i, int code) {
        i.setClass(c, ActionReceiver.class);
        return new Notification.Action.Builder(null, text, PendingIntent.getBroadcast(c, code, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)).build();
    }

    private static void show(Context c, String tag, Notification.Builder b) {
        c.getSystemService(NotificationManager.class).notify(tag, 1, b.build()); // ignored if not allowed
    }

    static void landed(Context c, Db.Flight f, String city) {
        int h = f.id.hashCode();
        show(c, f.id, start(c, f.trip).setContentTitle("Landed in " + city)
                .setContentText((f.airline + " " + f.number + "  " + f.from + " to " + f.to).trim())
                .setOnlyAlertOnce(true)
                .addAction(button(c, "Final destination", new Intent("answer").putExtra("flight", f.id)
                        .putExtra("answer", "final"), h))
                .addAction(button(c, "Connection", new Intent("answer").putExtra("flight", f.id)
                        .putExtra("answer", "connection"), h + 1)));
    }

    /** Adds the flight number to the landing question, if that is still unanswered. */
    static void found(Context c, Db.Flight f) {
        if (f.answer.isEmpty()) landed(c, f, Tracker.airports(c).get(f.to).city);
    }

    static void choose(Context c, Db.Flight f) {
        Notification.Builder b = start(c, f.trip).setContentTitle("Which flight were you on?")
                .setContentText(f.from + " to " + f.to);
        String[] options = f.options.split("\n");
        for (int i = 0; i < options.length && i < 3; i++) {
            String[] o = options[i].split("\\|", -1);
            b.addAction(button(c, o[0], new Intent("choose").putExtra("flight", f.id)
                    .putExtra("option", options[i]), f.id.hashCode() + 2 + i));
        }
        show(c, f.id + CHOICE, b);
    }

    static void tripDone(Context c, Db.Trip t) {
        show(c, t.id, start(c, t.id).setContentTitle("Welcome home from " + t.name)
                .setContentText("Tap to see the trip and pick photos for an album."));
    }

    static void cancelChoice(Context c, String flight) { cancel(c, flight + CHOICE); }

    static void cancel(Context c, String tag) { c.getSystemService(NotificationManager.class).cancel(tag, 1); }
}
