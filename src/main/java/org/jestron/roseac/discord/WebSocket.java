package org.jestron.roseac.discord;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;

/** RFC 6455 istemcisi: metin iletileri, parcali cerceveler, ping/pong ve kapanis. Okuma tek is parcacigindan yapilir. */
final class WebSocket implements Closeable {

    private static final int MAX = 32 * 1024 * 1024;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private boolean closing;
    /** Karsi tarafin kapanis kodu; 1006 = kod gelmeden koptu. */
    volatile int closeCode = 1006;
    volatile String closeReason = "";

    private WebSocket(Socket socket, InputStream in, OutputStream out) {
        this.socket = socket;
        this.in = in;
        this.out = out;
    }

    static WebSocket connect(String url, int timeout) throws IOException {
        URI u = URI.create(url);
        Socket s = Wire.open(u, timeout);
        try {
            byte[] nonce = new byte[16];
            RANDOM.nextBytes(nonce);
            String key = Base64.getEncoder().encodeToString(nonce);
            OutputStream out = s.getOutputStream();
            out.write(("GET " + Wire.path(u) + " HTTP/1.1\r\nHost: " + Wire.host(u) + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: "
                    + key + "\r\nSec-WebSocket-Version: 13\r\nUser-Agent: " + Http.AGENT + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
            InputStream in = new BufferedInputStream(s.getInputStream());
            Map<String, String> head = Wire.head(in);
            if (!"101".equals(head.get("")) || !accept(key).equals(head.get("sec-websocket-accept"))) {
                throw new IOException("WebSocket kabul edilmedi: HTTP " + head.get(""));
            }
            return new WebSocket(s, in, out);
        } catch (IOException | RuntimeException e) {
            s.close();
            throw e;
        }
    }

    static String accept(String key) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.ISO_8859_1));
            return Base64.getEncoder().encodeToString(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Bu sure boyunca hicbir sey gelmezse okuma hata verir. */
    void silence(int ms) throws IOException {
        socket.setSoTimeout(ms);
    }

    /** @return sonraki metin iletisi; baglanti duzgun kapandiysa null */
    String read() throws IOException {
        ByteArrayOutputStream whole = null;
        while (true) {
            int a = in.read();
            if (a < 0) {
                return null;
            }
            int b = in.read();
            if (b < 0) {
                return null;
            }
            boolean last = (a & 0x80) != 0;
            int op = a & 15;
            long length = b & 127;
            if (length == 126) {
                byte[] n = Wire.exactly(in, 2);
                length = (n[0] & 255) << 8 | n[1] & 255;
            } else if (length == 127) {
                length = 0;
                for (byte n : Wire.exactly(in, 8)) {
                    length = length << 8 | n & 255;
                }
            }
            if (length < 0 || length > MAX || whole != null && whole.size() + length > MAX) {
                throw new IOException("cok buyuk ileti: " + length);
            }
            byte[] mask = (b & 0x80) != 0 ? Wire.exactly(in, 4) : null;
            byte[] data = Wire.exactly(in, (int) length);
            if (mask != null) {
                for (int i = 0; i < data.length; i++) {
                    data[i] ^= mask[i & 3];
                }
            }
            switch (op) {
                case 0:
                case 1:
                case 2:
                    if (op != 0 && last) {
                        return new String(data, StandardCharsets.UTF_8);
                    }
                    if (whole == null) {
                        whole = new ByteArrayOutputStream();
                    }
                    whole.write(data);
                    if (last) {
                        return new String(whole.toByteArray(), StandardCharsets.UTF_8);
                    }
                    break;
                case 8:
                    if (data.length >= 2) {
                        closeCode = (data[0] & 255) << 8 | data[1] & 255;
                        closeReason = new String(data, 2, data.length - 2, StandardCharsets.UTF_8);
                    } else {
                        closeCode = 1005;
                    }
                    close(1000);
                    return null;
                case 9:
                    frame(10, data);
                    break;
                default:
                    break;
            }
        }
    }

    void send(String text) throws IOException {
        frame(1, text.getBytes(StandardCharsets.UTF_8));
    }

    /** Istemci cerceveleri her zaman maskelenir. */
    private synchronized void frame(int op, byte[] data) throws IOException {
        if (closing) {
            throw new IOException("baglanti kapandi");
        }
        ByteArrayOutputStream b = new ByteArrayOutputStream(data.length + 14);
        b.write(0x80 | op);
        if (data.length < 126) {
            b.write(0x80 | data.length);
        } else if (data.length < 65536) {
            b.write(0x80 | 126);
            b.write(data.length >> 8);
            b.write(data.length);
        } else {
            b.write(0x80 | 127);
            for (int i = 56; i >= 0; i -= 8) {
                b.write((int) ((long) data.length >> i));
            }
        }
        byte[] mask = new byte[4];
        RANDOM.nextBytes(mask);
        b.write(mask, 0, 4);
        for (int i = 0; i < data.length; i++) {
            b.write(data[i] ^ mask[i & 3]);
        }
        out.write(b.toByteArray());
        out.flush();
    }

    /** Kapanis kodunu yollar ve baglantiyi birakir. Discord'da 1000 oturumu bitirir, 4000 surdurulebilir birakir. */
    void close(int code) {
        synchronized (this) {
            if (!closing) {
                try {
                    frame(8, new byte[]{(byte) (code >> 8), (byte) code});
                } catch (IOException ignored) {
                    // Zaten kopmus
                }
                closing = true;
            }
        }
        close();
    }

    @Override
    public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
            // Zaten kapali
        }
    }
}
