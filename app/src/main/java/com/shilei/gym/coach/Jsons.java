package com.shilei.gym.coach;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.shilei.gym.agent.AgentRunner.Invalid;
import java.io.*;
import java.math.BigDecimal;
import java.util.Arrays;

/** Reject duplicate keys, type coercion and excessive nesting at the wire boundary. */
final class Jsons {
    private Jsons() {}
    static final Gson GSON = new GsonBuilder().disableHtmlEscaping().setStrictness(Strictness.STRICT).create();

    static JsonObject parse(String input) {
        check(input != null && input.length() <= 65536);
        try (JsonReader reader = new JsonReader(new StringReader(input))) {
            reader.setStrictness(Strictness.STRICT);
            JsonElement result = read(reader, 0);
            check(reader.peek() == JsonToken.END_DOCUMENT);
            return object(result);
        } catch (IOException | RuntimeException badJson) {
            throw new Invalid();
        }
    }

    private static JsonElement read(JsonReader in, int depth) throws IOException {
        check(depth <= 14);
        switch (in.peek()) {
            case BEGIN_ARRAY:
                JsonArray a = new JsonArray();
                in.beginArray();
                while (in.hasNext()) {
                    check(a.size() < 512);
                    a.add(read(in, depth + 1));
                }
                in.endArray();
                return a;
            case BEGIN_OBJECT:
                JsonObject o = new JsonObject();
                in.beginObject();
                while (in.hasNext()) {
                    String key = in.nextName();
                    check(key.length() <= 128 && !o.has(key) && o.size() < 128);
                    o.add(key, read(in, depth + 1));
                }
                in.endObject();
                return o;
            case STRING: return new JsonPrimitive(in.nextString());
            case NUMBER:
                String literal = in.nextString();
                check(literal.length() <= 32);
                return new JsonPrimitive(new BigDecimal(literal));
            case BOOLEAN: return new JsonPrimitive(in.nextBoolean());
            case NULL: in.nextNull(); return JsonNull.INSTANCE;
            default: throw new Invalid();
        }
    }
    static void check(boolean ok) { if (!ok) throw new Invalid(); }
    static void keys(JsonObject o, String... allowed) {
        check(Arrays.asList(allowed).containsAll(o.keySet()));
    }
    static boolean has(JsonObject o, String key) { return o.has(key) && !o.get(key).isJsonNull(); }
    static JsonObject object(JsonElement e) {
        check(e != null && e.isJsonObject());
        return e.getAsJsonObject();
    }
    static JsonArray array(JsonObject o, String key, int min, int max) {
        check(has(o, key) && o.get(key).isJsonArray());
        JsonArray a = o.getAsJsonArray(key);
        check(a.size() >= min && a.size() <= max);
        return a;
    }
    static String string(JsonElement e, int max) {
        check(e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString());
        String s = e.getAsString();
        check(s.length() <= max);
        return s;
    }
    static String text(JsonObject o, String key, int max) {
        String value = string(o.get(key), max).trim();
        check(!value.isEmpty());
        return value;
    }
    static int number(JsonObject o, String key, int min, int max) {
        JsonElement e = o.get(key);
        check(e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()
                && e.getAsString().matches("[0-9]{1,9}"));
        int v = e.getAsInt();
        check(v >= min && v <= max);
        return v;
    }
}
