package com.davenn.travelbuddy;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** The only two places this app talks to: davenn.com and OpenSky. */
final class Net {
    @SuppressWarnings("serial")
    static final class Denied extends IOException { Denied(String m) { super(m); } }

    private static final class Reply { int code; String body; }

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

    static String openSkyToken(String id, String secret) throws IOException {
        Reply r = send("https://auth.opensky-network.org/auth/realms/opensky-network/protocol/openid-connect/token",
                new String[0][], "application/x-www-form-urlencoded",
                "grant_type=client_credentials&client_id=" + URLEncoder.encode(id, "UTF-8")
                        + "&client_secret=" + URLEncoder.encode(secret, "UTF-8"));
        if (r.code == 400 || r.code == 401) throw new Denied("OpenSky did not accept that client ID and secret");
        if (r.code != 200) throw new IOException("OpenSky error " + r.code);
        try {
            return new JSONObject(r.body).getString("access_token");
        } catch (JSONException e) {
            throw new IOException("OpenSky did not answer properly");
        }
    }

    /** kind is "arrival" or "departure"; begin and end are Unix seconds. */
    static List<Matcher.Seen> openSky(String kind, String icao, long begin, long end, String token) throws IOException {
        String[][] h = token == null ? new String[0][] : new String[][] {{"Authorization", "Bearer " + token}};
        Reply r = send("https://opensky-network.org/api/flights/" + kind + "?airport=" + icao
                + "&begin=" + begin + "&end=" + end, h, null, null);
        List<Matcher.Seen> out = new ArrayList<>();
        if (r.code == 404) return out; // how OpenSky says "none"
        if (r.code == 401 || r.code == 403) throw new Denied("OpenSky needs a free client ID and secret");
        if (r.code != 200) throw new IOException("OpenSky error " + r.code);
        try {
            JSONArray a = new JSONArray(r.body);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Matcher.Seen(text(o, "callsign"), text(o, "estDepartureAirport"),
                        text(o, "estArrivalAirport"), o.optLong("firstSeen"), o.optLong("lastSeen")));
            }
        } catch (JSONException e) {
            throw new IOException("OpenSky did not answer properly");
        }
        return out;
    }

    private static String text(JSONObject o, String k) { return o.isNull(k) ? null : o.optString(k); }
}
