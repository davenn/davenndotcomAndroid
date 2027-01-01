package com.davenn.glucosebuddy;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Talks to davenn.com's bg_embed, which never calls Dexcom. Keeps the token and the last reading. */
final class Api {
    private static final String URL_ = "https://davenn.com/api.php?action=bg_embed";

    private static Reading last;    // shared by the phone screen and the car
    private static String problem;  // why the newest fetch failed, or null

    private Api() {}

    static String token(Context c) { return c.getSharedPreferences("glucose", Context.MODE_PRIVATE).getString("token", ""); }

    static void setToken(Context c, String t) {
        c.getSharedPreferences("glucose", Context.MODE_PRIVATE).edit().putString("token", t).apply();
        synchronized (Api.class) { last = null; problem = null; }
    }

    static synchronized Reading last() { return last; }

    static synchronized String problem() { return problem; }

    /** Call off the main thread. A failed fetch keeps the last reading, which ages by itself. */
    static void refresh(Context c) {
        String token = token(c);
        Reading r = null;
        String p = null;
        if (token.isEmpty()) {
            p = "Add the read token in Glucose Buddy on your phone";
        } else {
            try {
                r = fetch(token);
                if (r == null) p = "davenn.com has no reading";
            } catch (Refused e) {
                p = "davenn.com refused the token";
            } catch (IOException e) {
                p = "Can't reach davenn.com";
            }
        }
        synchronized (Api.class) {
            if (!token.equals(token(c))) return; // the token changed while this was running
            if (r != null) last = r;
            problem = p;
        }
    }

    @SuppressWarnings("serial")
    private static final class Refused extends IOException {}

    private static Reading fetch(String token) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(URL_).openConnection();
        try {
            h.setConnectTimeout(10_000);
            h.setReadTimeout(20_000);
            h.setUseCaches(false);
            h.setInstanceFollowRedirects(false); // never carry the token to another address
            h.setRequestProperty("X-BG-Token", token); // a header, so it stays out of access logs
            int code = h.getResponseCode();
            if (code == 401) throw new Refused();
            if (code != 200) throw new IOException("HTTP " + code);
            InputStream in = h.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[1024];
            for (int n; (n = in.read(b)) > 0 && out.size() < 65_536; ) out.write(b, 0, n);
            return Reading.parse(out.toString("UTF-8"), System.currentTimeMillis());
        } finally {
            h.disconnect();
        }
    }
}
