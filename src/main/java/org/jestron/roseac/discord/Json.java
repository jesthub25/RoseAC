package org.jestron.roseac.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.Collection;

/** Kisa JSON kurma ve guvenli okuma yardimcilari. */
final class Json {

    private Json() {
    }

    /** @param kv ad, deger, ad, deger... */
    static JsonObject object(Object... kv) {
        JsonObject o = new JsonObject();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            o.add((String) kv[i], of(kv[i + 1]));
        }
        return o;
    }

    static JsonArray array(Object... values) {
        JsonArray a = new JsonArray();
        for (Object v : values) {
            a.add(of(v));
        }
        return a;
    }

    private static JsonElement of(Object v) {
        if (v == null) {
            return JsonNull.INSTANCE;
        }
        if (v instanceof JsonElement) {
            return (JsonElement) v;
        }
        if (v instanceof Number) {
            return new JsonPrimitive((Number) v);
        }
        if (v instanceof Boolean) {
            return new JsonPrimitive((Boolean) v);
        }
        if (v instanceof Collection) {
            return array(((Collection<?>) v).toArray());
        }
        return new JsonPrimitive(String.valueOf(v));
    }

    /** Yoksa ya da null ise bos metin. */
    static String text(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e == null || !e.isJsonPrimitive() ? "" : e.getAsString();
    }

    static JsonObject child(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e == null || !e.isJsonObject() ? new JsonObject() : e.getAsJsonObject();
    }

    static JsonArray list(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e == null || !e.isJsonArray() ? new JsonArray() : e.getAsJsonArray();
    }

    static int number(JsonObject o, String key, int fallback) {
        try {
            JsonElement e = o.get(key);
            return e == null || e.isJsonNull() ? fallback : e.getAsInt();
        } catch (RuntimeException ex) {
            return fallback;
        }
    }
}
