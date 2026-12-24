package dev.formz.core.io;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.formz.core.FormzException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Typed, size-limited access to untrusted JSON. */
public final class Json {
    public static final long MAX_BYTES = 8L * 1024 * 1024;
    private static final int MAX_DEPTH = 64;

    private Json() {}

    public static JsonObject readObject(Path file) throws FormzException {
        try {
            if (Files.size(file) > MAX_BYTES) {
                throw new FormzException(file.getFileName() + " is larger than 8 MB");
            }
            return parseObject(Files.readString(file, StandardCharsets.UTF_8), file.getFileName().toString());
        } catch (IOException e) {
            throw new FormzException("Cannot read " + file.getFileName() + ": " + e.getMessage(), e);
        }
    }

    public static JsonObject parseObject(String text, String source) throws FormzException {
        // Deeply nested input would overflow the parser's stack, so check depth first.
        int depth = 0;
        boolean inString = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (c == '\\') i++;
                else if (c == '"') inString = false;
            } else if (c == '"') {
                inString = true;
            } else if (c == '{' || c == '[') {
                if (++depth > MAX_DEPTH) throw new FormzException(source + " is nested too deeply");
            } else if (c == '}' || c == ']') {
                depth--;
            }
        }
        try {
            JsonElement element = JsonParser.parseString(text);
            if (!element.isJsonObject()) throw new FormzException(source + " must contain a JSON object");
            return element.getAsJsonObject();
        } catch (RuntimeException e) {
            throw new FormzException(source + " is not valid JSON: " + e.getMessage(), e);
        }
    }

    public static String string(JsonObject o, String key) throws FormzException {
        String value = string(o, key, null);
        if (value == null || value.isBlank()) throw new FormzException("Missing \"" + key + "\"");
        return value;
    }

    public static String string(JsonObject o, String key, String fallback) throws FormzException {
        if (!o.has(key)) return fallback;
        JsonElement e = o.get(key);
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
            throw new FormzException("\"" + key + "\" must be text");
        }
        return e.getAsString();
    }

    public static boolean bool(JsonObject o, String key, boolean fallback) throws FormzException {
        if (!o.has(key)) return fallback;
        JsonElement e = o.get(key);
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean()) {
            throw new FormzException("\"" + key + "\" must be true or false");
        }
        return e.getAsBoolean();
    }

    public static double number(JsonObject o, String key, double fallback, double min, double max)
            throws FormzException {
        if (!o.has(key)) return fallback;
        double value = asNumber(o.get(key), key);
        if (value < min || value > max) {
            throw new FormzException("\"" + key + "\" must be between " + min + " and " + max);
        }
        return value;
    }

    public static int integer(JsonObject o, String key, int fallback, int min, int max) throws FormzException {
        double value = number(o, key, fallback, min, max);
        if (value != Math.rint(value)) throw new FormzException("\"" + key + "\" must be a whole number");
        return (int) value;
    }

    public static double asNumber(JsonElement e, String what) throws FormzException {
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            throw new FormzException("\"" + what + "\" must be a number");
        }
        double value = e.getAsDouble();
        if (!Double.isFinite(value)) throw new FormzException("\"" + what + "\" must be finite");
        return value;
    }

    public static double[] vector(JsonElement e, int length, String what) throws FormzException {
        if (e == null || !e.isJsonArray() || e.getAsJsonArray().size() != length) {
            throw new FormzException("\"" + what + "\" must be a list of " + length + " numbers");
        }
        double[] out = new double[length];
        for (int i = 0; i < length; i++) out[i] = asNumber(e.getAsJsonArray().get(i), what);
        return out;
    }

    public static JsonObject object(JsonObject o, String key) throws FormzException {
        if (!o.has(key)) return new JsonObject();
        if (!o.get(key).isJsonObject()) throw new FormzException("\"" + key + "\" must be an object");
        return o.getAsJsonObject(key);
    }

    public static JsonArray array(JsonObject o, String key) throws FormzException {
        if (!o.has(key)) return new JsonArray();
        if (!o.get(key).isJsonArray()) throw new FormzException("\"" + key + "\" must be a list");
        return o.getAsJsonArray(key);
    }
}
