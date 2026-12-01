package net.kdt.pojavlaunch.wayfire;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Игра по сети, сторона гостя (порт net.js: Mux). Игра подключается к локальному порту, а весь трафик
 * идёт кадрами [тип(1) | номер соединения(4) | данные] по WebRTC-каналу лаунчера.
 * Хозяином на телефоне быть пока нельзя: нужен сервер Minecraft, а Pojav запускает одну игру.
 */
final class WayfireNet {
    interface Out { void send(String peer, byte[] frame); }

    private static final int T_OPEN = 1, T_DATA = 2, T_CLOSE = 3, CHUNK = 15000;
    private final Out out;
    private final Map<String, Mux> muxes = new HashMap<>();

    WayfireNet(Out out) { this.out = out; }

    synchronized int open(String peer, String role) throws IOException {
        close(peer);
        if (!"join".equals(role)) throw new IOException("Хозяином игры на телефоне быть пока нельзя. Открой игру на ПК, а здесь зайди к другу.");
        Mux m = new Mux(peer);
        muxes.put(peer, m);
        return m.listen();
    }

    synchronized void receive(String peer, byte[] buf) {
        Mux m = muxes.get(peer);
        if (m != null) m.receive(buf);
    }

    synchronized void close(String peer) {
        Mux m = muxes.remove(peer);
        if (m != null) m.close();
    }

    synchronized void closeAll() {
        for (Mux m : muxes.values()) m.close();
        muxes.clear();
    }

    private static byte[] frame(int t, int id, byte[] data, int len) {
        byte[] f = new byte[5 + len];
        f[0] = (byte) t;
        f[1] = (byte) (id >>> 24); f[2] = (byte) (id >>> 16); f[3] = (byte) (id >>> 8); f[4] = (byte) id;
        if (len > 0) System.arraycopy(data, 0, f, 5, len);
        return f;
    }

    private final class Mux {
        private final String peer;
        private ServerSocket server;
        private final Map<Integer, Socket> streams = new ConcurrentHashMap<>();
        private final AtomicInteger next = new AtomicInteger(1);
        private volatile boolean closed;

        Mux(String peer) { this.peer = peer; }

        int listen() throws IOException {
            server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
            Thread t = new Thread(() -> {
                try {
                    while (!closed) {
                        Socket s = server.accept();
                        s.setTcpNoDelay(true);
                        int id = next.getAndIncrement();
                        streams.put(id, s);
                        out.send(peer, frame(T_OPEN, id, null, 0));
                        pump(id, s);
                    }
                } catch (IOException ignored) { /* закрыт */ }
            }, "wf-net-accept");
            t.setDaemon(true);
            t.start();
            return server.getLocalPort();
        }

        private void pump(int id, Socket s) {
            Thread t = new Thread(() -> {
                byte[] b = new byte[CHUNK];
                try (InputStream in = s.getInputStream()) {
                    int n;
                    while ((n = in.read(b)) > 0) out.send(peer, frame(T_DATA, id, b, n));
                } catch (IOException ignored) { /* соединение закрыто */ }
                if (streams.remove(id) != null && !closed) out.send(peer, frame(T_CLOSE, id, null, 0));
            }, "wf-net-" + id);
            t.setDaemon(true);
            t.start();
        }

        void receive(byte[] b) {
            if (closed || b.length < 5) return;
            int t = b[0] & 0xFF, id = ((b[1] & 0xFF) << 24) | ((b[2] & 0xFF) << 16) | ((b[3] & 0xFF) << 8) | (b[4] & 0xFF);
            Socket s = streams.get(id);
            if (s == null) return;
            if (t == T_DATA) {
                try { OutputStream o = s.getOutputStream(); o.write(b, 5, b.length - 5); o.flush(); } catch (IOException e) { try { s.close(); } catch (IOException ignored) { } }
            } else if (t == T_CLOSE) {
                streams.remove(id);
                try { s.close(); } catch (IOException ignored) { }
            }
        }

        void close() {
            closed = true;
            for (Socket s : streams.values()) { try { s.close(); } catch (IOException ignored) { } }
            streams.clear();
            try { if (server != null) server.close(); } catch (IOException ignored) { }
        }
    }
}
