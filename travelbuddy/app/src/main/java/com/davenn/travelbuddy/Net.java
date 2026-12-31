package com.davenn.travelbuddy;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** The only two places this app talks to: davenn.com and FlightAware. */
final class Net {
    @SuppressWarnings("serial")
    static final class Denied extends IOException { Denied(String m) { super(m); } }

    private static final class Reply { int code; String body; }

    static final int MAX_PAGES = 2; // 15 flights a page, 5 cents each

    private Net() {}

    private static Reply send(String url, String[][] headers, String type, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(15_000);
            c.setReadTimeout(30_000);
            c.setInstanceFollowRedirects(false); // never carry a sign-in to another address
            for (String[] h : headers) c.setRequestProperty(h[0], h[1]);
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", type);
                c.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
            }
            Reply r = new Reply();
            r.code = c.getResponseCode();
            InputStream in = r.code >= 400 ? c.getErrorStream() : c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (in != null) {
                byte[] b = new byte[8192];
                for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
            }
            r.body = new String(out.toByteArray(), StandardCharsets.UTF_8);
            return r;
        } finally {
            c.disconnect();
        }
    }

    /** One davenn.com API call. Throws Denied when the sign-in is wrong or has ended. */
    static JSONObject davenn(String action, String token, JSONObject body) throws IOException {
        String[][] h = token == null ? new String[0][] : new String[][] {{"X-Auth-Token", token}};
        Reply r = send("https://davenn.com/api.php?action=" + action, h, "application/json", body.toString());
        JSONObject o;
        try {
            o = new JSONObject(r.body);
        } catch (JSONException e) {
            throw new IOException("davenn.com did not answer properly (" + r.code + ")");
        }
        if (r.code == 401) throw new Denied(o.optString("error", "Sign in again"));
        if (r.code != 200) throw new IOException(o.optString("error", "davenn.com error " + r.code));
        return o;
    }

    static final class Flights {
        final List<Matcher.Seen> list = new ArrayList<>();
        boolean complete; // false when there were more flights than we asked to pay for
        int pages;        // what FlightAware charges by
    }

    /**
     * Nonstop flights from one airport to another, by FlightAware's AeroAPI. Codes are ICAO,
     * times are Unix seconds, and FlightAware only looks back 10 days.
     */
    static Flights flightAware(String from, String to, long start, long end, String key) throws IOException {
        Reply r = send("https://aeroapi.flightaware.com/aeroapi/airports/" + from + "/flights/to/" + to
                + "?type=Airline&connection=nonstop&max_pages=" + MAX_PAGES
                + "&start=" + Instant.ofEpochSecond(start) + "&end=" + Instant.ofEpochSecond(end),
                new String[][] {{"x-apikey", key}, {"Accept", "application/json"}}, null, null);
        if (r.code == 401 || r.code == 403) throw new Denied("FlightAware did not accept that key");
        if (r.code == 429) throw new IOException("FlightAware is busy or this month's lookups are used up");
        if (r.code != 200) throw new IOException("FlightAware error " + r.code);
        try {
            JSONObject o = new JSONObject(r.body);
            Flights out = new Flights();
            out.pages = Math.max(1, o.optInt("num_pages", 1));
            out.complete = o.isNull("links") || o.getJSONObject("links").isNull("next");
            JSONArray a = o.getJSONArray("flights");
            for (int i = 0; i < a.length(); i++) {
                JSONArray segments = a.getJSONObject(i).getJSONArray("segments");
                if (segments.length() != 1) continue;
                JSONObject f = segments.getJSONObject(0);
                List<String> shares = new ArrayList<>();
                JSONArray c = f.optJSONArray("codeshares_iata");
                for (int k = 0; c != null && k < c.length(); k++) shares.add(c.optString(k));
                out.list.add(new Matcher.Seen(text(f, "operator_iata"), text(f, "flight_number"), shares,
                        time(f, "actual_off"), time(f, "actual_on")));
            }
            return out;
        } catch (JSONException | DateTimeException e) {
            throw new IOException("FlightAware did not answer properly");
        }
    }

    private static long time(JSONObject o, String k) {
        String s = text(o, k);
        return s == null || s.isEmpty() ? 0 : OffsetDateTime.parse(s).toEpochSecond();
    }

    private static String text(JSONObject o, String k) { return o.isNull(k) ? null : o.optString(k); }
}
