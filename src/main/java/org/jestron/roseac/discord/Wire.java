package org.jestron.roseac.discord;

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Ek kutuphane olmadan TLS baglantisi ve HTTP/1.1 basliklari: WebSocket ve PATCH istegi bunu kullanir (Java 8'de ikisi de yok). */
final class Wire {

    private static final int MAX_LINE = 16_384;

    private Wire() {
    }

    static Socket open(URI u, int timeout) throws IOException {
        boolean tls = u.getScheme().equals("https") || u.getScheme().equals("wss");
        int port = u.getPort() > 0 ? u.getPort() : tls ? 443 : 80;
        Socket plain = new Socket();
        try {
            plain.setTcpNoDelay(true);
            plain.setSoTimeout(timeout);
            plain.connect(new InetSocketAddress(u.getHost(), port), timeout);
            if (!tls) {
                return plain;
            }
            SSLSocket s = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(plain, u.getHost(), port, true);
            SSLParameters p = s.getSSLParameters();
            // Sertifikanin gercekten bu adrese ait oldugu denetlenir
            p.setEndpointIdentificationAlgorithm("HTTPS");
            s.setSSLParameters(p);
            s.startHandshake();
            return s;
        } catch (IOException | RuntimeException e) {
            plain.close();
            throw e;
        }
    }

    static String host(URI u) {
        return u.getPort() > 0 ? u.getHost() + ":" + u.getPort() : u.getHost();
    }

    static String path(URI u) {
        String p = u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath();
        return u.getRawQuery() == null ? p : p + "?" + u.getRawQuery();
    }

    static String line(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(64);
        int c;
        while ((c = in.read()) != '\n') {
            if (c < 0) {
                throw new EOFException("baglanti yarida kesildi");
            }
            if (b.size() > MAX_LINE) {
                throw new IOException("cok uzun baslik");
            }
            if (c != '\r') {
                b.write(c);
            }
        }
        return new String(b.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    /** Durum kodu "" anahtarinda, digerleri kucuk harfli adlariyla. */
    static Map<String, String> head(InputStream in) throws IOException {
        Map<String, String> out = new HashMap<>();
        String[] first = line(in).split(" ", 3);
        if (first.length < 2 || !first[0].startsWith("HTTP/")) {
            throw new IOException("HTTP cevabi degil");
        }
        out.put("", first[1]);
        String l;
        while (!(l = line(in)).isEmpty()) {
            int colon = l.indexOf(':');
            if (colon > 0) {
                out.put(l.substring(0, colon).trim().toLowerCase(Locale.ROOT), l.substring(colon + 1).trim());
            }
        }
        return out;
    }

    static byte[] exactly(InputStream in, int n) throws IOException {
        byte[] b = new byte[n];
        int at = 0;
        while (at < n) {
            int k = in.read(b, at, n - at);
            if (k < 0) {
                throw new EOFException("baglanti yarida kesildi");
            }
            at += k;
        }
        return b;
    }
}
