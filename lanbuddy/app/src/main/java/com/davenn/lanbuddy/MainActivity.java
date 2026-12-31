package com.davenn.lanbuddy;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Map;

public final class MainActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView status, address, details;
    private Button toggle, chat;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            render();
            handler.postDelayed(this, 1000);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        int pad = dp(24);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, pad, pad, pad);

        status = text(col, 18, 0xFFB9C7DD);
        address = text(col, 30, 0xFFFFFFFF);
        toggle = new Button(this);
        toggle.setTextSize(20);
        toggle.setMinHeight(dp(64));
        toggle.setOnClickListener(v -> toggle());
        col.addView(toggle);
        Button hotspot = new Button(this);
        hotspot.setText("Open hotspot settings");
        hotspot.setOnClickListener(v -> openHotspotSettings());
        col.addView(hotspot);
        chat = new Button(this);
        chat.setText("Join the chat on this phone");
        chat.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_VIEW,
                Uri.parse("http://127.0.0.1:" + HostService.port + "/"))));
        col.addView(chat);
        details = text(col, 17, 0xFFE4EAF4);
        details.setTextIsSelectable(true);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF10233F);
        scroll.addView(col);
        if (Build.VERSION.SDK_INT >= 30) {
            scroll.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets i = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return insets;
            });
        }
        setContentView(scroll);

        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override protected void onStart() { super.onStart(); handler.post(tick); }

    @Override protected void onStop() { handler.removeCallbacks(tick); super.onStop(); }

    private void toggle() {
        Intent i = new Intent(this, HostService.class);
        if (HostService.running) stopService(i); else startForegroundService(i);
        handler.postDelayed(this::render, 200);
    }

    private void openHotspotSettings() {
        try {
            startActivity(new Intent("android.settings.TETHER_SETTINGS"));
        } catch (ActivityNotFoundException | SecurityException e) {
            startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
        }
    }

    private void render() {
        boolean on = HostService.running;
        toggle.setText(on ? "Stop" : "Start");
        status.setText(on ? "Hosting. Guests type:" : "Stopped");
        chat.setEnabled(on);
        String suffix = HostService.port == 80 ? "" : ":" + HostService.port;
        address.setText(on ? HostService.HOST_NAME + suffix : "Turn on your hotspot, then tap Start");

        StringBuilder sb = new StringBuilder();
        if (HostService.error != null) sb.append(HostService.error).append("\n\n");
        WebServer web = HostService.web;
        MdnsResponder mdns = HostService.mdns;
        if (on && web != null) {
            List<Net.Link> links = Net.links();
            if (links.isEmpty()) {
                sb.append("No hotspot or Wi-Fi found yet.\n");
            } else {
                sb.append("Backup addresses:\n");
                for (Net.Link l : links) {
                    sb.append("http://").append(l.address.getHostAddress()).append(suffix)
                            .append("  (").append(l.nif.getName()).append(")\n");
                }
            }
            sb.append("\nName lookups answered: ").append(mdns == null ? 0 : mdns.answered()).append('\n');
            sb.append("In the chat now: ").append(String.join(", ", web.room.online())).append('\n');
            sb.append("Messages: ").append(web.room.messageCount()).append('\n');
            Map<String, String> guests = web.guests();
            sb.append("Guests who opened the page: ").append(guests.size()).append('\n');
            for (Map.Entry<String, String> g : guests.entrySet()) {
                sb.append("  ").append(g.getKey()).append(" by ").append(g.getValue()).append('\n');
            }
        }
        String next = sb.toString();
        if (!next.contentEquals(details.getText())) details.setText(next);
    }

    private TextView text(LinearLayout parent, int sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setPadding(0, dp(8), 0, dp(8));
        parent.addView(t);
        return t;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
