package com.davenn.wifichat;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * The whole chat: a small web server that every phone on the hotspot opens in its browser.
 * It has no Android in it, so it also runs on a desktop JVM for testing.
 *
 *   GET  /        the page
 *   GET  /events  a stream (server-sent events) of messages and who is here
 *   POST /send    one message
 *   POST /here    each phone, every 20 seconds
 *
 * Everything is in memory and gone when the app stops. The hotspot's password is what
 * keeps strangers out. Each phone picks a random secret token, which only the server sees;
 * others know it by a number, so nobody can post as someone else.
 */
final class ChatServer {
    private static final int KEEP = 500, MAX_BODY = 16384, MAX_LINE = 8192, MAX_CONNECTIONS = 80, MAX_PEOPLE = 200;
    /** A phone out of range closes nothing, and writes to it seem to work for minutes. This is how it is found out. */
    private static final long SILENT_NANOS = TimeUnit.SECONDS.toNanos(100);

    private static final class Person { int n; String name; int open; volatile long seen; }
    private static final class Msg { long seq; String json; }
    /** One open stream. */
    private static final class Feed { final LinkedBlockingQueue<String> q = new LinkedBlockingQueue<>(1000); Socket s; }

    private final byte[] page;
    private final String boot = Long.toString(System.nanoTime(), 36);
    private final Object lock = new Object();
    private final Map<String, Person> people = new LinkedHashMap<>();
    private final ArrayDeque<Msg> log = new ArrayDeque<>();
    private final Set<String> sent = new HashSet<>();
    private final Set<Feed> feeds = new HashSet<>();
    private final Set<Socket> sockets = new HashSet<>();
    private long seq = 0;
    private ServerSocket server;
    private volatile boolean closed;

    ChatServer(byte[] page) { this.page = page; }

    /** Starts on the first free port of the ten from `port`, and returns the one it got. */
    int start(int port) throws IOException {
        IOException last = null;
        for (int p = port; p < port + 10; p++) {
            try { server = new ServerSocket(p); break; } catch (IOException e) { last = e; }
        }
        if (server == null) throw last;
        Thread t = new Thread(this::accept, "chat-accept");
        t.setDaemon(true); t.start();
        return server.getLocalPort();
    }

    void stop() {
        closed = true;
        try { server.close(); } catch (IOException e) { /* already closed */ }
        synchronized (lock) { for (Socket s : sockets) quiet(s); }
    }

    private static void quiet(Socket s) { try { s.close(); } catch (IOException e) { /* already closed */ } }

    private void accept() {
        while (!closed) {
            final Socket s;
            try { s = server.accept(); } catch (IOException e) {
                if (closed) return;
                try { Thread.sleep(200); } catch (InterruptedException x) { return; }
                continue;
            }
            synchronized (lock) {
                if (closed || sockets.size() >= MAX_CONNECTIONS) { quiet(s); continue; }
                sockets.add(s);
            }
            Thread t = new Thread(() -> {
                try { s.setSoTimeout(15000); s.setTcpNoDelay(true); handle(s); }
                catch (IOException | RuntimeException e) { /* the phone went away, or sent nonsense */ }
                finally { quiet(s); synchronized (lock) { sockets.remove(s); } }
            }, "chat-client");
            t.setDaemon(true); t.start();
        }
    }

    // One request per connection: simple, and plenty for a few phones.
    private void handle(Socket s) throws IOException {
        InputStream in = new BufferedInputStream(s.getInputStream());
        OutputStream out = s.getOutputStream();
        String[] first = line(in).split(" ");
        if (first.length < 2) return;
        Map<String, String> head = new HashMap<>();
        for (String l; !(l = line(in)).isEmpty(); ) {
            int c = l.indexOf(':');
            if (c > 0 && head.size() < 60) head.put(l.substring(0, c).trim().toLowerCase(java.util.Locale.ROOT), l.substring(c + 1).trim());
        }
        // Only ever reached by address. A name here would be a website pointing its own name at this phone.
        String host = head.get("host");
        if (host == null || !host.matches("(localhost|[0-9.]+|\\[[0-9a-fA-F:.%]+])(:\\d+)?")) { reply(out, "403 Forbidden", "text/plain", "Open this by its address."); return; }
        String path = first[1], query = "";
        int q = path.indexOf('?');
        if (q >= 0) { query = path.substring(q + 1); path = path.substring(0, q); }

        if (first[0].equals("GET") && path.equals("/")) { reply(out, "200 OK", "text/html; charset=utf-8", page); return; }
        if (first[0].equals("GET") && path.equals("/events")) { events(s, out, form(query)); return; }
        if (first[0].equals("POST") && (path.equals("/send") || path.equals("/here"))) {
            // Another website open on the same phone cannot set this header, so it cannot post here.
            if (!"1".equals(head.get("x-chat"))) { reply(out, "403 Forbidden", "text/plain", "no"); return; }
            int n;
            try { n = Integer.parseInt(String.valueOf(head.get("content-length"))); } catch (NumberFormatException e) { n = -1; }
            if (n < 0 || n > MAX_BODY) { reply(out, "413 Payload Too Large", "text/plain", "too long"); return; }
            byte[] b = new byte[n];
            for (int i = 0, r; i < n; i += r) if ((r = in.read(b, i, n - i)) < 0) return;
            Map<String, String> f = form(new String(b, StandardCharsets.UTF_8));
            boolean ok = path.equals("/here") ? here(f) : send(f);
            reply(out, ok ? "200 OK" : "400 Bad Request", "text/plain", ok ? "ok" : "no");
            return;
        }
        reply(out, "404 Not Found", "text/plain", "Not found");
    }

    private boolean here(Map<String, String> f) {
        synchronized (lock) { Person p = people.get(cut(f.get("t"), 64)); if (p != null) p.seen = System.nanoTime(); return p != null; }
    }

    private boolean send(Map<String, String> f) {
        String text = cut(f.get("x"), 2000).trim(), mid = cut(f.get("m"), 40);
        synchronized (lock) {
            Person p = people.get(cut(f.get("t"), 64));
            if (p == null || text.isEmpty()) return false;
            // A phone that never heard back sends the same message again. Say yes, but post it once.
            if (!mid.isEmpty() && !sent.add(p.n + "/" + mid)) return true;
            post("\"n\":" + p.n + ",\"name\":" + str(p.name) + ",\"x\":" + str(text));
        }
        return true;
    }

    /** Holding the lock: adds a line to the chat and sends it to everyone. */
    private void post(String fields) {
        Msg m = new Msg();
        m.seq = ++seq; m.json = "{\"q\":" + m.seq + ",\"t\":" + System.currentTimeMillis() + "," + fields + "}";
        log.add(m); if (log.size() > KEEP) log.remove();
        tell("m", m.json);
    }

    private void tell(String event, String json) {
        for (Feed f : feeds) if (!f.q.offer("event: " + event + "\ndata: " + json + "\n\n")) quiet(f.s);   // hopelessly behind; it will reconnect
    }

    private String roster() {
        StringBuilder b = new StringBuilder("[");
        for (Person p : people.values()) if (p.open > 0) { if (b.length() > 1) b.append(','); b.append("{\"n\":").append(p.n).append(",\"name\":").append(str(p.name)).append('}'); }
        return b.append(']').toString();
    }

    private void events(Socket s, OutputStream out, Map<String, String> f) throws IOException {
        String token = cut(f.get("t"), 64), name = cut(f.get("name"), 20).trim();
        if (token.length() < 16 || name.isEmpty()) { reply(out, "400 Bad Request", "text/plain", "no"); return; }
        long since = 0;
        // After the app restarts, numbering starts again, so an old place in the chat means nothing.
        if (boot.equals(f.get("boot"))) try { since = Long.parseLong(String.valueOf(f.get("since"))); } catch (NumberFormatException e) { /* from the start */ }

        Feed me = new Feed(); me.s = s;
        StringBuilder start = new StringBuilder("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n");
        Person p;
        synchronized (lock) {
            p = people.get(token);
            boolean fresh = p == null;
            if (fresh) {
                if (people.size() >= MAX_PEOPLE) { quiet(s); return; }
                p = new Person(); p.n = people.size() + 1; people.put(token, p);
            }
            p.name = name; p.open++; p.seen = System.nanoTime();
            if (fresh) post("\"sys\":" + str(name + " joined"));
            start.append("event: hi\ndata: {\"n\":").append(p.n).append(",\"boot\":\"").append(boot).append("\"}\n\n");
            for (Msg m : log) if (m.seq > since) start.append("event: m\ndata: ").append(m.json).append("\n\n");
            feeds.add(me);
            tell("who", roster());
        }
        try {
            out.write(start.toString().getBytes(StandardCharsets.UTF_8)); out.flush();
            while (!closed && System.nanoTime() - p.seen < SILENT_NANOS) {
                // The ping is how each side finds out that the other has gone.
                String e = me.q.poll(8, TimeUnit.SECONDS);
                out.write((e == null ? "event: ping\ndata: 1\n\n" : e).getBytes(StandardCharsets.UTF_8)); out.flush();
            }
        } catch (InterruptedException e) { /* stopping */
        } finally {
            synchronized (lock) { feeds.remove(me); p.open--; if (p.open == 0) tell("who", roster()); }
        }
    }

    // ── Small parts ──
    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int c; (c = in.read()) != '\n'; ) {
            if (c < 0 || b.size() > MAX_LINE) throw new IOException("bad request");
            if (c != '\r') b.write(c);
        }
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    private static Map<String, String> form(String s) throws IOException {
        Map<String, String> m = new HashMap<>();
        for (String kv : s.split("&")) { int i = kv.indexOf('='); if (i > 0) m.put(kv.substring(0, i), URLDecoder.decode(kv.substring(i + 1), "UTF-8")); }
        return m;
    }

    private static String cut(String s, int n) { return s == null ? "" : s.length() > n ? s.substring(0, n) : s; }

    private static String str(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 32 || c == 0x2028 || c == 0x2029 || Character.isSurrogate(c)) b.append(String.format("\\u%04x", (int) c));
            else b.append(c);
        }
        return b.append('"').toString();
    }

    private static void reply(OutputStream out, String status, String type, String body) throws IOException { reply(out, status, type, body.getBytes(StandardCharsets.UTF_8)); }
    private static void reply(OutputStream out, String status, String type, byte[] body) throws IOException {
        out.write(("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
            + "\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(body); out.flush();
    }
}
