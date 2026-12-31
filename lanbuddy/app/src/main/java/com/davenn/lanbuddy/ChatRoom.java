package com.davenn.lanbuddy;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * One chat room over WebSockets. Messages live in memory only.
 *
 * Text frames are newline-separated fields.
 *   Guest to host: join, token, last seen id, nickname | say, text
 *   Host to guest: joined, nickname | msg, id, kind (me/them/info), nickname, text | count, n
 */
final class ChatRoom {
    private static final int MAX_TEXT = 500, MAX_NICK = 24, HISTORY = 200, MAX_FRAME = 8192;

    private static final class Message {
        final long id; final String token, nick, text;
        Message(long id, String token, String nick, String text) {
            this.id = id; this.token = token; this.nick = nick; this.text = text;
        }
    }

    private static final class Frame {
        final int op; final byte[] data;
        Frame(int op, byte[] data) { this.op = op; this.data = data; }
    }

    private final class Client {
        final Socket socket;
        final LinkedBlockingQueue<Frame> outbox = new LinkedBlockingQueue<>(500);
        String token;

        Client(Socket s) { socket = s; }

        /** Never blocks, so one slow phone can't hold up the room. */
        void send(int op, byte[] data) {
            if (!outbox.offer(new Frame(op, data))) close();
        }

        void send(String text) { send(1, text.getBytes(StandardCharsets.UTF_8)); }

        void close() { try { socket.close(); } catch (IOException ignored) { } }
    }

    private final List<Client> clients = new ArrayList<>();
    private final Map<String, String> nicks = new HashMap<>(); // token to nickname
    private final ArrayDeque<Message> history = new ArrayDeque<>();
    private long nextId = System.currentTimeMillis(); // stays ahead of ids from an earlier run

    /** Nicknames connected right now. */
    synchronized List<String> online() {
        List<String> out = new ArrayList<>();
        for (Client c : clients) {
            String n = nicks.get(c.token);
            if (!out.contains(n)) out.add(n);
        }
        return out;
    }

    synchronized int messageCount() {
        int n = 0;
        for (Message m : history) if (!m.token.isEmpty()) n++;
        return n;
    }

    synchronized void close() { for (Client c : new ArrayList<>(clients)) c.close(); }

    /** Takes over the connection after the HTTP upgrade request; returns when the guest leaves. */
    void serve(Socket socket, InputStream rawIn, OutputStream out, String key) throws IOException {
        out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                + "Sec-WebSocket-Accept: " + accept(key) + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
        socket.setSoTimeout(60_000); // Pings go out every 20 s, so silence means they left.
        socket.setTcpNoDelay(true);
        Client c = new Client(socket);
        Thread writer = new Thread(() -> write(c, out), "chat-write");
        writer.setDaemon(true);
        writer.start();
        try {
            read(c, new DataInputStream(rawIn));
        } finally {
            writer.interrupt();
            c.close();
            leave(c);
        }
    }

    private void write(Client c, OutputStream out) {
        try {
            while (!c.socket.isClosed()) {
                Frame f = c.outbox.poll(20, TimeUnit.SECONDS);
                if (f == null) f = new Frame(9, new byte[0]); // ping
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                b.write(0x80 | f.op);
                int n = f.data.length;
                if (n < 126) b.write(n);
                else { b.write(126); b.write(n >>> 8); b.write(n); }
                b.write(f.data, 0, n);
                out.write(b.toByteArray());
                out.flush();
                if (f.op == 8) break;
            }
        } catch (IOException | InterruptedException ignored) {
            // Guest is gone.
        }
        c.close();
    }

    private void read(Client c, DataInputStream in) throws IOException {
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        while (true) {
            int b0 = in.readUnsignedByte(), b1 = in.readUnsignedByte();
            int op = b0 & 15;
            long len = b1 & 127;
            if (len == 126) len = in.readUnsignedShort();
            else if (len == 127) len = in.readLong();
            if ((b1 & 128) == 0 || len < 0 || len + message.size() > MAX_FRAME) return;
            byte[] mask = new byte[4];
            in.readFully(mask);
            byte[] data = new byte[(int) len];
            in.readFully(data);
            for (int i = 0; i < data.length; i++) data[i] ^= mask[i & 3];
            if (op == 8) return;
            if (op == 9) { c.send(10, data); continue; }
            if (op > 2) continue;
            message.write(data, 0, data.length);
            if ((b0 & 128) == 0) continue;
            handle(c, new String(message.toByteArray(), StandardCharsets.UTF_8));
            message.reset();
        }
    }

    private synchronized void handle(Client c, String text) {
        if (text.startsWith("join\n") && c.token == null) {
            String[] f = text.split("\n", 4);
            if (f.length < 4 || !f[1].matches("[0-9a-f]{32}")) { c.close(); return; }
            long last;
            try { last = Long.parseLong(f[2]); } catch (NumberFormatException e) { last = 0; }
            String nick = clean(f[3], MAX_NICK);
            if (nick.isEmpty()) nick = "Guest";
            boolean already = false;
            for (Client o : clients) if (o.token.equals(f[1])) already = true;
            String before = nicks.get(f[1]);
            nick = unique(nick, f[1]);
            nicks.put(f[1], nick);
            c.token = f[1];
            c.send("joined\n" + nick);
            for (Message m : history) if (m.id > last) c.send(encode(m, c));
            clients.add(c);
            if (!already && before == null) post("", "", nick + " joined");
            count();
        } else if (text.startsWith("say\n") && c.token != null) {
            String body = clean(text.substring(4), MAX_TEXT);
            if (!body.isEmpty()) post(c.token, nicks.get(c.token), body);
        }
    }

    private synchronized void leave(Client c) { if (clients.remove(c)) count(); }

    private void post(String token, String nick, String text) {
        Message m = new Message(++nextId, token, nick, text);
        history.add(m);
        if (history.size() > HISTORY) history.remove();
        for (Client c : new ArrayList<>(clients)) c.send(encode(m, c));
    }

    private void count() {
        int n = online().size();
        for (Client c : clients) c.send("count\n" + n);
    }

    private static String encode(Message m, Client c) {
        String kind = m.token.isEmpty() ? "info" : m.token.equals(c.token) ? "me" : "them";
        return "msg\n" + m.id + "\n" + kind + "\n" + m.nick + "\n" + m.text;
    }

    private String unique(String nick, String token) {
        String candidate = nick;
        for (int i = 2; ; i++) {
            boolean taken = false;
            for (Map.Entry<String, String> e : nicks.entrySet()) {
                if (!e.getKey().equals(token) && e.getValue().equalsIgnoreCase(candidate)) taken = true;
            }
            if (!taken) return candidate;
            candidate = nick + " " + i;
        }
    }

    /** One line, no control characters, limited length without splitting an emoji. */
    private static String clean(String s, int max) {
        s = s.replaceAll("\\p{Cntrl}+", " ").trim();
        if (s.codePointCount(0, s.length()) > max) s = s.substring(0, s.offsetByCodePoints(0, max));
        return s;
    }

    private static String accept(String key) throws IOException {
        try {
            byte[] h = MessageDigest.getInstance("SHA-1").digest(
                    (key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII));
            return Base64.getEncoder().encodeToString(h);
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }
}
