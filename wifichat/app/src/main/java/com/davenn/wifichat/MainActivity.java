package com.davenn.wifichat;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.WindowInsets;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The address for everyone else to open, and below it the same chat page they see. */
public final class MainActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView label, address;
    private LinearLayout root;
    private WebView web;
    private boolean loaded, wasUp, asked;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        int pad = dp(16);
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(getColor(R.color.page));
        LinearLayout bar = new LinearLayout(this); bar.setGravity(Gravity.CENTER_VERTICAL); bar.setPadding(pad, dp(8), dp(8), dp(8));
        LinearLayout words = new LinearLayout(this); words.setOrientation(LinearLayout.VERTICAL);
        label = new TextView(this); label.setTextColor(getColor(R.color.muted)); label.setTextSize(13);
        address = new TextView(this); address.setTextColor(getColor(R.color.text)); address.setTextSize(19); address.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); address.setTextIsSelectable(true);
        words.addView(label); words.addView(address);
        Button stop = new Button(this, null, android.R.attr.borderlessButtonStyle); stop.setText("Stop"); stop.setAllCaps(false); stop.setOnClickListener(v -> askStop());
        bar.addView(words, new LinearLayout.LayoutParams(0, -2, 1)); bar.addView(stop);
        root.addView(bar); newWeb();
        // Android 15 draws apps behind the system bars and the keyboard, so make room for them here.
        root.setOnApplyWindowInsetsListener((v, in) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom); return WindowInsets.CONSUMED;
            }
            v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(), in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in.consumeSystemWindowInsets();
        });
        setContentView(root);
        // Only so the "running" notice can show. The chat works either way.
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{ android.Manifest.permission.POST_NOTIFICATIONS }, 1);
    }

    private void newWeb() {
        web = new WebView(this); web.setBackgroundColor(getColor(R.color.page));
        web.getSettings().setJavaScriptEnabled(true); web.getSettings().setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            // Android may kill the page's own process to free memory, or it may crash. Unless
            // that is dealt with here, it takes the app and everyone's chat down with it.
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                if (v == web) { root.removeView(v); newWeb(); loaded = false; }   // tick() loads it again
                v.destroy(); return true;
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    @Override protected void onStart() {
        super.onStart();
        if (ChatService.port <= 0) { ChatService.port = 0; wasUp = loaded = asked = false; }
        tick.run();
    }
    @Override protected void onStop() { super.onStop(); ui.removeCallbacks(tick); }
    @Override protected void onDestroy() { web.destroy(); super.onDestroy(); }
    @Override public void onBackPressed() { moveTaskToBack(true); }

    private void startChat() {
        Intent i = new Intent(this, ChatService.class);
        try { if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i); asked = true; }
        catch (IllegalStateException e) { /* not allowed while the screen is off; tick() asks again */ }
    }

    // The hotspot can be turned on or off at any time, so keep looking.
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            int port = ChatService.port;
            if (port == 0 && !wasUp && !asked) startChat();
            if (port > 0) {
                wasUp = true;
                if (!loaded) { loaded = true; web.loadUrl("http://127.0.0.1:" + port + "/"); }
                List<String> at = addresses(port);
                show(at.isEmpty() ? "Nobody can join yet" : at.size() == 1 ? "On the same Wi-Fi, open in a browser" : "Open in a browser (try the first one)",
                    at.isEmpty() ? "Turn on your hotspot" : join(at));
            } else if (port < 0) show("The chat couldn't start", "Close the app and try again");
            else if (wasUp) { finishAndRemoveTask(); return; }   // stopped from the notification
            ui.postDelayed(this, wasUp ? 2000 : 150);
        }
    };
    private void show(String l, String a) { if (!l.contentEquals(label.getText())) label.setText(l); if (!a.contentEquals(address.getText())) address.setText(a); }
    private static String join(List<String> l) { StringBuilder b = new StringBuilder(); for (String s : l) { if (b.length() > 0) b.append('\n'); b.append(s); } return b.toString(); }

    /** This phone's addresses on local networks, its own hotspot first. Mobile data and VPNs are left out. */
    private static List<String> addresses(int port) {
        List<String> hotspot = new ArrayList<>(), other = new ArrayList<>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                String name = n.getName();
                if (!n.isUp() || n.isLoopback() || name.matches("(rmnet|r_rmnet|ccmni|pdp|ppp|tun|dummy|v4-|clat).*")) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress())
                        (name.matches("(ap|swlan|softap|wlan[1-9]|wifi_br).*") ? hotspot : other).add(a.getHostAddress() + ":" + port);
            }
        } catch (SocketException | NullPointerException e) { /* none just now */ }
        hotspot.addAll(other);
        return hotspot;
    }

    private void askStop() {
        new AlertDialog.Builder(this).setTitle("Stop the chat?").setMessage("It ends for everyone, and the messages are gone.")
            .setPositiveButton("Stop chat", (d, w) -> { ui.removeCallbacks(tick); stopService(new Intent(this, ChatService.class)); finishAndRemoveTask(); })
            .setNegativeButton("Keep going", null).show();
    }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
}
