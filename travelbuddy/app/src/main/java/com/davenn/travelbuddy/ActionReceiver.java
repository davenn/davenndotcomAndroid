package com.davenn.travelbuddy;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Notification buttons, and locations other apps asked for that Android shares with us. */
public final class ActionReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent i) {
        Context c = context.getApplicationContext();
        PendingResult result = goAsync();
        new Thread(() -> {
            try {
                String flight = i.getStringExtra("flight");
                if ("answer".equals(i.getAction())) {
                    Tracker.answer(c, flight, i.getStringExtra("answer"));
                } else if ("choose".equals(i.getAction())) {
                    choose(c, flight, i.getStringExtra("option"));
                } else if ("location".equals(i.getAction())) {
                    android.location.Location l = i.getParcelableExtra(android.location.LocationManager.KEY_LOCATION_CHANGED);
                    if (Tracker.onLocation(c, l)) WatchJob.soon(c, 5);
                }
            } finally {
                result.finish();
            }
        }).start();
        if (!"location".equals(i.getAction())) WatchJob.soon(c, 0); // send the change
    }

    static void choose(Context c, String flight, String option) {
        String[] o = option.split("\\|", -1);
        Tracker.setFlight(c, flight, o[0], o[1], Long.parseLong(o[2]) * 1000, Long.parseLong(o[3]) * 1000);
    }
}
