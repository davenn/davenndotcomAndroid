package com.davenn.lanbuddy;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Tiny HTTP server for the chat page. Everything it serves is built in. */
final class WebServer {
    private final String hostName;
    private final Map<String, String> guests = new LinkedHashMap<>();
    final ChatRoom room = new ChatRoom();
    private ServerSocket server;
    private ExecutorService pool;

    WebServer(String hostName) { this.hostName = hostName; }

    /** Tries each port in turn and returns the one that worked. */
    int start(int... ports) throws IOException {
        IOException last = new IOException("no ports given");
        for (int port : ports) {
            ServerSocket s = new ServerSocket();
            try {
                s.setReuseAddress(true);
                s.bind(new InetSocketAddress(port));
            } catch (IOException e) {
                s.close();
                last = e;
                continue;
            }
            server = s;
            pool = new ThreadPoolExecutor(0, 128, 30, TimeUnit.SECONDS, new SynchronousQueue<>());
            Thread t = new Thread(() -> accept(s), "web-accept");
            t.setDaemon(true);
            t.start();
            return s.getLocalPort();
        }
        throw last;
    }

    void stop() {
        try { if (server != null) server.close(); } catch (IOException ignored) { }
        room.close();
        if (pool != null) pool.shutdownNow();
    }

    /** Guest IP to how they got here: "name" or "IP". */
    Map<String, String> guests() {
        synchronized (guests) { return new LinkedHashMap<>(guests); }
    }

    private void accept(ServerSocket s) {
        while (!s.isClosed()) {
            Socket c;
            try {
                c = s.accept();
            } catch (IOException e) {
                if (s.isClosed()) return;
                try { Thread.sleep(200); } catch (InterruptedException ie) { return; }
                continue;
            }
            try {
                pool.execute(() -> serve(c));
            } catch (RejectedExecutionException full) {
                try { c.close(); } catch (IOException ignored) { }
            }
        }
    }

    private void serve(Socket c) {
        try (Socket sock = c) {
            sock.setSoTimeout(10_000);
            InputStream in = new BufferedInputStream(sock.getInputStream());
            String request = readLine(in);
            if (request == null) return;
            String host = "";
            String key = null, origin = null;
            String line;
            int headers = 0;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                if (++headers > 100) return;
                int colon = line.indexOf(':');
                if (colon < 0) continue;
                String value = line.substring(colon + 1).trim();
                switch (line.substring(0, colon).trim().toLowerCase(Locale.ROOT)) {
                    case "host": host = value; break;
                    case "sec-websocket-key": key = value; break;
                    case "origin": origin = value; break;
                    default: break;
                }
            }
            String[] parts = request.split(" ");
            OutputStream out = sock.getOutputStream();
            if (parts.length < 2) {
                send(out, "400 Bad Request", "text/plain", "Bad request", false);
                return;
            }
            boolean head = parts[0].equals("HEAD");
            if (!head && !parts[0].equals("GET")) {
                send(out, "405 Method Not Allowed", "text/plain", "Not allowed", false);
                return;
            }
            String path = parts[1].split("\\?", 2)[0];
            if (path.equals("/chat") && key != null) {
                // Only our own page may open the chat, not some other site in a guest's browser.
                if (origin != null && !origin.equalsIgnoreCase("http://" + host)) {
                    send(out, "403 Forbidden", "text/plain", "Forbidden", false);
                    return;
                }
                room.serve(sock, in, out, key);
                return;
            }
            if (!path.equals("/")) {
                send(out, "404 Not Found", "text/plain", "Not found", head);
                return;
            }
            String bare = host.replaceAll(":\\d+$", "").toLowerCase(Locale.ROOT);
            boolean byName = bare.equals(hostName) || bare.equals(hostName + ".");
            String ip = sock.getInetAddress().getHostAddress();
            synchronized (guests) {
                // Once a guest has got in by name, keep that result.
                if (!"name".equals(guests.get(ip))) guests.put(ip, byName ? "name" : "IP");
            }
            send(out, "200 OK", "text/html; charset=utf-8", Page.HTML, head);
        } catch (IOException ignored) {
            // Guest dropped off.
        }
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') return sb.toString();
            if (b != '\r') sb.append((char) b);
            if (sb.length() > 8192) throw new IOException("line too long");
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    private static void send(OutputStream out, String status, String type, String body, boolean head)
            throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        out.write(("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + b.length
                + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        if (!head) out.write(b);
        out.flush();
    }
}
