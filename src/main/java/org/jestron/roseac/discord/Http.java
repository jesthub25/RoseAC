package org.jestron.roseac.discord;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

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

    static JsonElement parse(String s) {
        try {
            return GSON.fromJson(s, JsonElement.class);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Iletiye eklenen dosya. */
    static final class Attachment {
        final String name;
        final byte[] data;

        Attachment(String name, byte[] data) {
            this.name = name;
            this.data = data;
        }
    }

    /** @param token bossa yetki basligi gonderilmez */
    static Reply send(String method, String url, String token, String json) throws IOException {
        return send(method, url, token, json == null ? null : json.getBytes(StandardCharsets.UTF_8), "application/json");
    }

    /** Dosyali ileti: JSON ve dosya ayni istekte (multipart/form-data). */
    static Reply send(String method, String url, String token, String json, Attachment file) throws IOException {
        if (file == null) {
            return send(method, url, token, json);
        }
        String line = "RoseAC" + Long.toHexString(System.nanoTime()) + "x";
        ByteArrayOutputStream b = new ByteArrayOutputStream(file.data.length + json.length() + 512);
        b.write(("--" + line + "\r\nContent-Disposition: form-data; name=\"payload_json\"\r\nContent-Type: application/json\r\n\r\n" + json + "\r\n--" + line
                + "\r\nContent-Disposition: form-data; name=\"files[0]\"; filename=\"" + file.name + "\"\r\nContent-Type: application/octet-stream\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8));
        b.write(file.data);
        b.write(("\r\n--" + line + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return send(method, url, token, b.toByteArray(), "multipart/form-data; boundary=" + line);
    }

    /** Adres Discord'un kendi dosya sunucusunda mi. */
    static boolean ours(String url) {
        return url.matches("https://(cdn\\.discordapp\\.com|media\\.discordapp\\.net)/\\S+") || url.startsWith("http://127.0.0.1:") && Bot.API.startsWith("http://127.0.0.1:");
    }

    /** @return icerik; indirilemediyse ya da max bayttan buyukse null */
    static byte[] download(String url, int max) {
        if (!ours(url)) {
            return null;
        }
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(TIMEOUT);
            c.setReadTimeout(TIMEOUT);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", AGENT);
            try {
                if (c.getResponseCode() != 200 || c.getContentLength() > max) {
                    return null;
                }
                try (InputStream in = c.getInputStream()) {
                    ByteArrayOutputStream b = new ByteArrayOutputStream(Math.max(4096, c.getContentLength()));
                    byte[] part = new byte[16384];
                    int n;
                    while ((n = in.read(part)) > 0) {
                        if (b.size() + n > max) {
                            return null;
                        }
                        b.write(part, 0, n);
                    }
                    return b.toByteArray();
                }
            } finally {
                c.disconnect();
            }
        } catch (IOException e) {
            return null;
        }
    }

    private static Reply send(String method, String url, String token, byte[] data, String type) throws IOException {
        if (method.equals("PATCH")) {
            return raw(method, url, token, data == null ? new byte[0] : data, type);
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
            c.setFixedLengthStreamingMode(data.length);
            c.setRequestProperty("Content-Type", type);
            try (OutputStream o = c.getOutputStream()) {
                o.write(data);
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
    private static Reply raw(String method, String url, String token, byte[] data, String type) throws IOException {
        URI u = URI.create(url);
        try (Socket s = Wire.open(u, TIMEOUT)) {
            String head = method + " " + Wire.path(u) + " HTTP/1.1\r\nHost: " + Wire.host(u) + "\r\nUser-Agent: " + AGENT
                    + (token.isEmpty() ? "" : "\r\nAuthorization: Bot " + token)
                    + "\r\nContent-Type: " + type + "\r\nContent-Length: " + data.length + "\r\nAccept: */*\r\nConnection: close\r\n\r\n";
            OutputStream o = s.getOutputStream();
            o.write(head.getBytes(StandardCharsets.ISO_8859_1));
            o.write(data);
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
