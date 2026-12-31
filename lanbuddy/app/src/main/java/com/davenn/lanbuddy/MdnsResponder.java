package com.davenn.lanbuddy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Minimal mDNS responder (RFC 6762) that answers for one host name.
 *
 * iPhones and Macs send ordinary multicast queries from port 5353. Android's resolver
 * sends "one-shot" queries from a random port and needs a direct reply that repeats
 * its query ID and question. Both are handled.
 */
final class MdnsResponder {
    static final int PORT = 5353;
    private static final int TYPE_A = 1, TYPE_AAAA = 28, TYPE_NSEC = 47, TYPE_ANY = 255;
    private static final int TTL = 120, LEGACY_TTL = 10;

    private final String name;
    private final InetAddress group;
    private final Map<String, Net.Link> joined = new HashMap<>();
    private MulticastSocket socket;
    private volatile boolean running;
    private volatile int answered;

    MdnsResponder(String hostName) throws IOException {
        name = hostName.toLowerCase(Locale.ROOT);
        group = InetAddress.getByAddress(new byte[] {(byte) 224, 0, 0, (byte) 251});
    }

    int answered() { return answered; }

    synchronized void start() throws IOException {
        MulticastSocket s = new MulticastSocket(null);
        s.setReuseAddress(true); // Android's own mDNS service also uses 5353.
        s.bind(new InetSocketAddress(PORT));
        s.setTimeToLive(255);
        socket = s;
        running = true;
        thread(this::receiveLoop, "mdns-receive");
        thread(this::watchLoop, "mdns-watch");
    }

    void stop() {
        synchronized (this) {
            if (!running) return;
            for (Net.Link l : joined.values()) multicast(l, 0); // TTL 0 = goodbye
            running = false;
            joined.clear();
            socket.close();
        }
    }

    private static void thread(Runnable r, String n) {
        Thread t = new Thread(r, n);
        t.setDaemon(true);
        t.start();
    }

    /** Hotspot addresses change on every restart, so keep re-checking and re-announcing. */
    private void watchLoop() {
        int repeats = 0;
        while (running) {
            if (refresh()) repeats = 3;
            if (repeats > 0) {
                repeats--;
                synchronized (this) {
                    if (running) for (Net.Link l : joined.values()) multicast(l, TTL);
                }
            }
            try { Thread.sleep(repeats > 0 ? 1000 : 3000); } catch (InterruptedException e) { return; }
        }
    }

    private boolean refresh() {
        Map<String, Net.Link> now = new HashMap<>();
        for (Net.Link l : Net.links()) now.put(l.key(), l);
        boolean changed = false;
        synchronized (this) {
            if (!running) return false;
            for (String k : joined.keySet().toArray(new String[0])) {
                if (!now.containsKey(k)) {
                    try { socket.leaveGroup(new InetSocketAddress(group, PORT), joined.get(k).nif); }
                    catch (IOException ignored) { }
                    joined.remove(k);
                }
            }
            for (Map.Entry<String, Net.Link> e : now.entrySet()) {
                if (joined.containsKey(e.getKey())) continue;
                try {
                    socket.joinGroup(new InetSocketAddress(group, PORT), e.getValue().nif);
                } catch (IOException ex) {
                    boolean sameNif = false;
                    for (Net.Link l : joined.values()) {
                        if (l.nif.getIndex() == e.getValue().nif.getIndex()) sameNif = true;
                    }
                    if (!sameNif) continue; // Not ready yet; retried on the next pass.
                }
                joined.put(e.getKey(), e.getValue());
                changed = true;
            }
        }
        return changed;
    }

    private void receiveLoop() {
        byte[] buf = new byte[9000];
        while (running) {
            DatagramPacket p = new DatagramPacket(buf, buf.length);
            try {
                socket.receive(p);
            } catch (IOException e) {
                if (!running) return;
                try { Thread.sleep(200); } catch (InterruptedException ie) { return; }
                continue;
            }
            try {
                handle(p);
            } catch (IOException | RuntimeException ignored) {
                // Malformed or undeliverable packet from the network: drop it.
            }
        }
    }

    private void handle(DatagramPacket p) throws IOException {
        byte[] d = p.getData();
        int len = p.getLength();
        if (len < 12 || (d[2] & 0x80) != 0) return; // too short, or a response
        int count = u16(d, 4);
        int pos = 12;
        boolean wantA = false, wantAaaa = false, unicast = false;
        int qStart = -1, qEnd = -1;
        for (int i = 0; i < count && pos < len; i++) {
            StringBuilder sb = new StringBuilder();
            int start = pos;
            pos = readName(d, len, pos, sb);
            if (pos + 4 > len) return;
            int type = u16(d, pos), cls = u16(d, pos + 2);
            pos += 4;
            if (!sb.toString().toLowerCase(Locale.ROOT).equals(name)) continue;
            int c = cls & 0x7fff;
            if (c != 1 && c != 255) continue;
            if (type == TYPE_A || type == TYPE_ANY) wantA = true;
            else if (type == TYPE_AAAA) wantAaaa = true;
            else continue;
            if ((cls & 0x8000) != 0) unicast = true;
            if (qStart < 0) { qStart = start; qEnd = pos; }
        }
        if (!wantA && !wantAaaa) return;

        synchronized (this) {
            if (!running) return;
            Net.Link link = null;
            for (Net.Link l : joined.values()) {
                if (l.contains(p.getAddress()) && (link == null || l.prefix > link.prefix)) link = l;
            }
            if (link == null) return; // Not from one of our local networks.
            answered++;
            if (p.getPort() != PORT) {
                byte[] reply = legacyReply(u16(d, 0), d, qStart, qEnd, wantA, link);
                socket.send(new DatagramPacket(reply, reply.length, p.getSocketAddress()));
            } else {
                byte[] reply = reply(link, TTL);
                if (unicast) socket.send(new DatagramPacket(reply, reply.length, p.getSocketAddress()));
                multicast(link, TTL);
            }
        }
    }

    private void multicast(Net.Link link, int ttl) {
        try {
            byte[] m = reply(link, ttl);
            socket.setNetworkInterface(link.nif);
            socket.send(new DatagramPacket(m, m.length, group, PORT));
        } catch (IOException ignored) {
            // The interface is going away; watchLoop will notice.
        }
    }

    /** The address, plus an NSEC record saying there is no IPv6 one, so guests don't wait for it. */
    private byte[] reply(Net.Link link, int ttl) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        header(o, 0, 0, 2);
        byte[] n = encodeName(name);
        o.write(n, 0, n.length);
        record(o, TYPE_A, 0x8001, ttl, link.address.getAddress());
        o.write(n, 0, n.length);
        ByteArrayOutputStream nsec = new ByteArrayOutputStream();
        nsec.write(n, 0, n.length);
        nsec.write(0);    // window 0
        nsec.write(1);    // one bitmap byte
        nsec.write(0x40); // only type 1 (A) exists
        record(o, TYPE_NSEC, 0x8001, ttl, nsec.toByteArray());
        return o.toByteArray();
    }

    private byte[] legacyReply(int id, byte[] d, int qs, int qe, boolean a, Net.Link link) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        header(o, id, 1, a ? 1 : 0);
        o.write(d, qs, qe - qs);
        if (a) {
            byte[] n = encodeName(name);
            o.write(n, 0, n.length);
            record(o, TYPE_A, 1, LEGACY_TTL, link.address.getAddress());
        }
        return o.toByteArray();
    }

    private static void header(ByteArrayOutputStream o, int id, int questions, int answers) {
        w16(o, id); w16(o, 0x8400); w16(o, questions); w16(o, answers); w16(o, 0); w16(o, 0);
    }

    private static void record(ByteArrayOutputStream o, int type, int cls, int ttl, byte[] data) {
        w16(o, type); w16(o, cls); w16(o, ttl >>> 16); w16(o, ttl); w16(o, data.length);
        o.write(data, 0, data.length);
    }

    private static void w16(ByteArrayOutputStream o, int v) { o.write(v >>> 8); o.write(v); }

    private static int u16(byte[] d, int i) { return (d[i] & 255) << 8 | (d[i + 1] & 255); }

    private static byte[] encodeName(String n) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (String part : n.split("\\.")) {
            byte[] b = part.getBytes(StandardCharsets.UTF_8);
            o.write(b.length);
            o.write(b, 0, b.length);
        }
        o.write(0);
        return o.toByteArray();
    }

    /** Reads a possibly compressed name; returns the position after it. */
    private static int readName(byte[] d, int len, int pos, StringBuilder out) throws IOException {
        int end = -1, jumps = 0;
        while (true) {
            if (pos >= len) throw new IOException("truncated name");
            int l = d[pos] & 255;
            if (l == 0) { pos++; break; }
            if ((l & 0xc0) == 0xc0) {
                if (pos + 1 >= len || ++jumps > 20) throw new IOException("bad pointer");
                if (end < 0) end = pos + 2;
                pos = (l & 0x3f) << 8 | (d[pos + 1] & 255);
                continue;
            }
            if (l > 63 || pos + 1 + l > len || out.length() > 255) throw new IOException("bad label");
            if (out.length() > 0) out.append('.');
            out.append(new String(d, pos + 1, l, StandardCharsets.UTF_8));
            pos += 1 + l;
        }
        return end < 0 ? pos : end;
    }
}
