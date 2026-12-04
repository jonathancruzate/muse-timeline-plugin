package com.jonathancruzate.metamusetimeline;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Uploader — streams the cached export file to Muse's VM upload
 * endpoint (raw body POST; token header; SHA-256 header the server
 * verifies before it imports anything). The token lives only in
 * TimelineStore on this phone and is never logged.
 */
public final class Uploader {
    private Uploader() {}

    public static final class Result {
        public final boolean ok;
        public final String out;
        public final String error;

        Result(boolean ok, String out, String error) {
            this.ok = ok;
            this.out = out;
            this.error = error;
        }
    }

    static Result upload(Context ctx, File file, String sha256, String fileName) {
        String url = TimelineStore.getString(ctx, TimelineStore.K_UPLOAD_URL,
                TimelineStore.DEFAULT_UPLOAD_URL);
        String token = TimelineStore.getString(ctx, TimelineStore.K_UPLOAD_TOKEN, null);
        if (token == null || token.isEmpty()) {
            return new Result(false, "", "upload_token_not_set: enter the upload token "
                    + "in the Muse Timeline settings once");
        }
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(30_000);
            conn.setReadTimeout(600_000);
            conn.setRequestProperty("X-Timeline-Token", token);
            conn.setRequestProperty("X-File-Name", fileName);
            conn.setRequestProperty("X-Sha256", sha256);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setFixedLengthStreamingMode(file.length());
            try (OutputStream os = conn.getOutputStream();
                 InputStream in = new FileInputStream(file)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            }
            int code = conn.getResponseCode();
            InputStream resp = code >= 200 && code < 300
                    ? conn.getInputStream() : conn.getErrorStream();
            String body = "";
            if (resp != null) {
                byte[] buf = new byte[8192];
                int n = resp.read(buf);
                if (n > 0) body = new String(buf, 0, n, "UTF-8");
            }
            if (code >= 200 && code < 300 && body.contains("\"ok\": true")) {
                TimelineStore.put(ctx, TimelineStore.K_LAST_UPLOAD_AT,
                        System.currentTimeMillis());
                TimelineStore.recordStatus(ctx, "uploaded");
                return new Result(true, body.trim(), null);
            }
            return new Result(false, "", "upload_http_" + code + ": "
                    + body.trim().substring(0, Math.min(200, body.trim().length())));
        } catch (Exception e) {
            return new Result(false, "", "upload_failed: "
                    + e.getClass().getSimpleName() + ": " + e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
