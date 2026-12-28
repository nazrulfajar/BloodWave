package com.nazrulfajar.bloodwave;

import org.json.JSONObject;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;
import javax.net.ssl.HttpsURLConnection;

final class Catalog {
    private static final AtomicLong NEXT_ID = new AtomicLong();
    static { System.loadLibrary("bw_jni"); }

    static native int next(int index, int count, boolean repeat);
    static native byte[] transform(int operation, byte[] input);
    static native byte[] api(byte[] input) throws IOException;

    static Object call(String op, Object payload) throws Exception {
        JSONObject request = new JSONObject();
        request.put("v", 1);
        request.put("id", NEXT_ID.incrementAndGet());
        request.put("op", op);
        request.put("payload", payload);
        byte[] raw = api(request.toString().getBytes(StandardCharsets.UTF_8));
        if (raw == null) throw new IOException("Blood API returned no data for " + op);
        JSONObject response = new JSONObject(new String(raw, StandardCharsets.UTF_8));
        if (!response.optBoolean("ok", false)) {
            String error = response.optString("error", "unknown");
            throw new IOException("Blood API " + op + " failed: " + error);
        }
        return response.opt("result");
    }

    static String formatDuration(long ms) {
        if (ms <= 0) return "";
        try {
            Object result = call("media.format_duration", new JSONObject().put("ms", ms));
            return result instanceof String ? (String)result : "";
        } catch (Exception failure) {
            return "";
        }
    }

    static JSONObject parseSearch(JSONObject payload) throws Exception {
        Object result = call("catalog.search.parse", payload);
        if (!(result instanceof JSONObject)) throw new IOException("Invalid search result");
        return (JSONObject)result;
    }

    private static byte[] post(boolean player, String value) throws Exception {
        int op = player ? 3 : 1;
        byte[] spec = transform(op, value.getBytes(StandardCharsets.UTF_8));
        if (spec == null) throw new IOException("Invalid request");
        JSONObject request = new JSONObject(new String(spec, StandardCharsets.UTF_8));
        HttpsURLConnection connection = (HttpsURLConnection)new URL(request.getString("url")).openConnection();
        try {
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(15000);
            connection.setInstanceFollowRedirects(false);
            connection.setDoOutput(true);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("User-Agent", request.getString("agent"));
            connection.setRequestProperty("X-YouTube-Client-Name", request.getString("client"));
            connection.setRequestProperty("X-YouTube-Client-Version", request.getString("version"));
            if (player) connection.setRequestProperty("Origin", "https://www.youtube.com");
            try (OutputStream out = connection.getOutputStream()) {
                out.write(request.getJSONObject("body").toString().getBytes(StandardCharsets.UTF_8));
            }
            if (connection.getResponseCode() != 200) throw new IOException("Service unavailable");
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            try (InputStream stream = connection.getInputStream()) {
                byte[] buffer = new byte[16384];
                int n;
                while ((n = stream.read(buffer)) != -1) {
                    if (body.size() + n > 8 * 1024 * 1024) throw new IOException("Response too large");
                    body.write(buffer, 0, n);
                }
            }
            return body.toByteArray();
        } finally {
            connection.disconnect();
        }
    }

    static String fetch(boolean player, String value) throws Exception {
        int op = player ? 3 : 1;
        byte[] body = post(player, value);
        byte[] result = transform(op + 1, body);
        if (result == null) throw new IOException(player ? "No playable result" : "Invalid search result");
        return new String(result, StandardCharsets.UTF_8);
    }

    static JSONObject searchPage(String value) throws Exception {
        return parseSearch(new JSONObject(new String(post(false, value), StandardCharsets.UTF_8)));
    }
}
