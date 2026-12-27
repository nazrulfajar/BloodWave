package com.nazrulfajar.bloodwave;

import org.json.JSONObject;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

final class Catalog {
    static { System.loadLibrary("bw_jni"); }

    static native int next(int index, int count, boolean repeat);
    static native byte[] transform(int operation, byte[] input);

    // The Blood ABI pairs request/response operations: search 1/2, player 3/4.
    static String fetch(boolean player, String value) throws Exception {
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
            byte[] result = transform(op + 1, body.toByteArray());
            if (result == null) throw new IOException("No playable result");
            return new String(result, StandardCharsets.UTF_8);
        } finally {
            connection.disconnect();
        }
    }
}
