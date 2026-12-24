package org.jestron.roseac.discord;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLPeerUnverifiedException;

/** JSON gonderip alan kucuk HTTP istemcisi. */
final class Http {

    static final class Reply {
        int code;
        String body = "";
        Map<String, String> headers = new HashMap<>();

        boolean ok() {
            return code >= 200 && code < 300;
        }

        /** Cevap nesne degilse bos nesne. */
        JsonObject json() {
            JsonElement e = parse(body);
            return e != null && e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
        }

        /** Discord "cok hizli" dediyse beklenecek sure (ms). */
        long retryAfter() {
            double s = -1;
            try {
                JsonObject o = json();
                s = o.has("retry_after") ? o.get("retry_after").getAsDouble() : Double.parseDouble(headers.getOrDefault("retry-after", "5"));
            } catch (RuntimeException ignored) {
                // Asagidaki varsayilan kullanilir
            }
            return s < 0 || s > 3600 ? 15_000 : (long) (s * 1000) + 100;
        }

        /** Hata aciklamasi: Discord'un ileti ve kodu, yoksa HTTP kodu. */
        String error() {
            JsonObject o = json();
            String m = o.has("message") && o.get("message").isJsonPrimitive() ? o.get("message").getAsString() : "";
            return "HTTP " + code + (m.isEmpty() ? "" : " (" + m + ")");
        }
    }

    private static final Gson GSON = new Gson();
    private static final int TIMEOUT = 8000;
    static final String AGENT = "DiscordBot (https://github.com/jesthub25/RoseAC, 1)";

    private Http() {
    }

    /**
     * Ag hatasinin anlasilir nedeni.
     *
     * @param never Discord'a hic baglanilamadi: engel olabilecegi de soylenir
     */
    static String why(IOException e, boolean never) {
        String s = null;
        for (Throwable t = e; t != null && s == null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof UnknownHostException) {
                s = "discord.com adresi bulunamadı (internet ya da DNS)";
            } else if (t instanceof CertificateException || t instanceof SSLPeerUnverifiedException) {
                s = "discord.com yerine başka bir site cevap veriyor (sertifika Discord'a ait değil)";
            } else if (t instanceof SocketTimeoutException) {
                s = "Discord cevap vermiyor (zaman aşımı)";
            } else if ((t instanceof SocketException || t instanceof SSLException || t instanceof EOFException) && !(t.getCause() instanceof CertificateException)) {
                s = "Discord bağlantısı kurulamıyor ya da hemen kesiliyor (" + t.getMessage() + ")";
            }
        }
        if (s == null) {
            return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
        return never ? s + ". Sunucunun ağı Discord'u engelliyor olabilir; Türkiye'deki sunucularda erişim engeli var" : s;
    }

    static JsonElement parse(String s) {
        try {
            return GSON.fromJson(s, JsonElement.class);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Iletiye eklenen dosya. */
    static final class Attachment {

        interface Source {
            InputStream open() throws IOException;
        }

        final String name;
        final long size;
        private final Source from;
        /** Agi doldurup oyunculari geciktirmesin: saniyede yaklasik 2 MB. */
        private final boolean gentle;

        Attachment(String name, byte[] data) {
            this(name, data.length, () -> new ByteArrayInputStream(data), false);
        }

        Attachment(String name, File file) {
            this(name, file.length(), () -> new FileInputStream(file), false);
        }

        private Attachment(String name, long size, Source from, boolean gentle) {
            this.name = name;
            this.size = size;
            this.from = from;
            this.gentle = gentle;
        }

        /** Discord'daki dosya: indirilirken yuklenir, bellekte ya da diskte durmaz. */
        static Attachment remote(String name, String url, long size) {
            return new Attachment(name, size, () -> fetch(url, size), true);
        }

        void write(OutputStream to) throws IOException {
            try (InputStream in = from.open()) {
                byte[] part = new byte[16_384];
                long left = size;
                int n, since = 0;
                while (left > 0 && (n = in.read(part, 0, (int) Math.min(part.length, left))) > 0) {
                    to.write(part, 0, n);
                    left -= n;
                    since += n;
                    if (gentle && since >= 65_536) {
                        since = 0;
                        Thread.sleep(30);
                    }
                }
                if (left > 0) {
                    throw new IOException("dosya yarim kaldi: " + name);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("durduruldu");
            }
        }
    }

    /** Istegin govdesi: baslik + dosya + son. */
    private static final class Body {
        final byte[] head;
        final Attachment file;
        final byte[] tail;

        Body(byte[] head, Attachment file, byte[] tail) {
            this.head = head;
            this.file = file;
            this.tail = tail;
        }

        long size() {
            return head.length + (file == null ? 0 : file.size) + tail.length;
        }

        void write(OutputStream o) throws IOException {
            o.write(head);
            if (file != null) {
                file.write(o);
            }
            o.write(tail);
        }
    }

    /** @param token bossa yetki basligi gonderilmez */
    static Reply send(String method, String url, String token, String json) throws IOException {
        return send(method, url, token, json == null ? null : new Body(json.getBytes(StandardCharsets.UTF_8), null, new byte[0]), "application/json");
    }

    /** Dosyali ileti: JSON ve dosya ayni istekte (multipart/form-data). */
    static Reply send(String method, String url, String token, String json, Attachment file) throws IOException {
        if (file == null) {
            return send(method, url, token, json);
        }
        String line = "RoseAC" + Long.toHexString(System.nanoTime()) + "x";
        return send(method, url, token, new Body(("--" + line + "\r\nContent-Disposition: form-data; name=\"payload_json\"\r\nContent-Type: application/json\r\n\r\n" + json + "\r\n--" + line
                + "\r\nContent-Disposition: form-data; name=\"files[0]\"; filename=\"" + file.name + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8),
                file, ("\r\n--" + line + "--\r\n").getBytes(StandardCharsets.UTF_8)), "multipart/form-data; boundary=" + line);
    }

    /** Adres Discord'un kendi dosya sunucusunda mi. */
    static boolean ours(String url) {
        return url.matches("https://(cdn\\.discordapp\\.com|media\\.discordapp\\.net)/\\S+") || url.startsWith("http://127.0.0.1:") && Bot.API.startsWith("http://127.0.0.1:");
    }

    /** Discord'daki dosyayi okur; boyu beklenen gibi degilse hata verir. */
    static InputStream fetch(String url, long size) throws IOException {
        if (!ours(url)) {
            throw new IOException("dosya adresi Discord'a ait degil");
        }
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(TIMEOUT);
        c.setReadTimeout(TIMEOUT);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("User-Agent", AGENT);
        if (c.getResponseCode() != 200 || c.getContentLengthLong() >= 0 && c.getContentLengthLong() != size) {
            c.disconnect();
            throw new IOException("dosya indirilemedi");
        }
        return c.getInputStream();
    }

    private static Reply send(String method, String url, String token, Body data, String type) throws IOException {
        if (method.equals("PATCH")) {
            return raw(method, url, token, data == null ? new Body(new byte[0], null, new byte[0]) : data, type);
        }
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(TIMEOUT);
        c.setReadTimeout(TIMEOUT);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("User-Agent", AGENT);
        if (!token.isEmpty()) {
            c.setRequestProperty("Authorization", "Bot " + token);
        }
        if (data != null) {
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(data.size());
            c.setRequestProperty("Content-Type", type);
            try (OutputStream o = c.getOutputStream()) {
                data.write(o);
            }
        }
        Reply r = new Reply();
        r.code = c.getResponseCode();
        for (String k : c.getHeaderFields().keySet()) {
            if (k != null) {
                r.headers.put(k.toLowerCase(Locale.ROOT), c.getHeaderField(k));
            }
        }
        InputStream in = r.code >= 400 ? c.getErrorStream() : c.getInputStream();
        if (in != null) {
            try {
                r.body = text(in);
            } finally {
                in.close();
            }
        }
        return r;
    }

    private static String text(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] part = new byte[4096];
        int n;
        while ((n = in.read(part)) > 0) {
            b.write(part, 0, n);
        }
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    /** HttpURLConnection PATCH bilmez. */
    private static Reply raw(String method, String url, String token, Body data, String type) throws IOException {
        URI u = URI.create(url);
        try (Socket s = Wire.open(u, TIMEOUT)) {
            String head = method + " " + Wire.path(u) + " HTTP/1.1\r\nHost: " + Wire.host(u) + "\r\nUser-Agent: " + AGENT
                    + (token.isEmpty() ? "" : "\r\nAuthorization: Bot " + token)
                    + "\r\nContent-Type: " + type + "\r\nContent-Length: " + data.size() + "\r\nAccept: */*\r\nConnection: close\r\n\r\n";
            OutputStream o = s.getOutputStream();
            o.write(head.getBytes(StandardCharsets.ISO_8859_1));
            data.write(o);
            o.flush();
            InputStream in = new BufferedInputStream(s.getInputStream());
            Reply r = new Reply();
            do {
                r.headers = Wire.head(in);
                r.code = Integer.parseInt(r.headers.get(""));
            } while (r.code == 100);
            if (r.code == 204 || r.code == 304) {
                return r;
            }
            if (r.headers.getOrDefault("transfer-encoding", "").toLowerCase(Locale.ROOT).contains("chunked")) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                int n;
                while ((n = Integer.parseInt(Wire.line(in).split(";")[0].trim(), 16)) > 0) {
                    b.write(Wire.exactly(in, n));
                    Wire.line(in);
                }
                r.body = new String(b.toByteArray(), StandardCharsets.UTF_8);
            } else if (r.headers.containsKey("content-length")) {
                r.body = new String(Wire.exactly(in, Integer.parseInt(r.headers.get("content-length"))), StandardCharsets.UTF_8);
            } else {
                r.body = text(in);
            }
            return r;
        }
    }
}
