package gateway;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/** Minimal Redis client (RESP protocol) with a small connection pool. No library needed. */
public class RedisClient {
    private static final class Conn {
        final Socket socket = new Socket();
        InputStream in;
        OutputStream out;
    }

    private final String host;
    private final int port;
    private final int timeoutMs;
    private final BlockingQueue<Conn> pool;

    public RedisClient(String host, int port, int poolSize, int timeoutMs) {
        this.host = host;
        this.port = port;
        this.timeoutMs = timeoutMs;
        this.pool = new ArrayBlockingQueue<>(poolSize);
        for (int i = 0; i < poolSize; i++) pool.add(new Conn());
    }

    /** Sends one command. Returns String, Long, List, or null (nil). */
    public Object command(String... args) throws IOException {
        Conn c;
        try {
            c = pool.poll(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
        if (c == null) throw new IOException("redis pool busy");
        boolean ok = false;
        try {
            if (!c.socket.isConnected() || c.socket.isClosed()) connect(c);
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            buf.write(("*" + args.length + "\r\n").getBytes(StandardCharsets.UTF_8));
            for (String a : args) {
                byte[] b = a.getBytes(StandardCharsets.UTF_8);
                buf.write(("$" + b.length + "\r\n").getBytes(StandardCharsets.UTF_8));
                buf.write(b);
                buf.write("\r\n".getBytes(StandardCharsets.UTF_8));
            }
            c.out.write(buf.toByteArray());
            c.out.flush();
            Object r = read(c.in);
            ok = true;
            return r;
        } finally {
            if (ok) {
                pool.add(c);
            } else {
                try { c.socket.close(); } catch (IOException ignored) { }
                Conn fresh = new Conn(); // replace a broken connection
                pool.add(fresh);
            }
        }
    }

    private void connect(Conn c) throws IOException {
        c.socket.connect(new InetSocketAddress(host, port), timeoutMs);
        c.socket.setSoTimeout(timeoutMs);
        c.socket.setTcpNoDelay(true);
        c.in = new BufferedInputStream(c.socket.getInputStream());
        c.out = c.socket.getOutputStream();
    }

    private static String line(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int ch;
        while ((ch = in.read()) != -1) {
            if (ch == '\r') {
                in.read(); // \n
                return sb.toString();
            }
            sb.append((char) ch);
        }
        throw new IOException("redis closed connection");
    }

    static Object read(InputStream in) throws IOException {
        int type = in.read();
        if (type == -1) throw new IOException("redis closed connection");
        String l = line(in);
        switch (type) {
            case '+': return l;
            case '-': throw new IOException("redis error: " + l);
            case ':': return Long.parseLong(l);
            case '$': {
                int n = Integer.parseInt(l);
                if (n < 0) return null;
                byte[] b = in.readNBytes(n);
                in.read(); in.read(); // \r\n
                return new String(b, StandardCharsets.UTF_8);
            }
            case '*': {
                int n = Integer.parseInt(l);
                if (n < 0) return null;
                List<Object> out = new ArrayList<>();
                for (int i = 0; i < n; i++) out.add(read(in));
                return out;
            }
            default: throw new IOException("bad redis reply type " + (char) type);
        }
    }
}
