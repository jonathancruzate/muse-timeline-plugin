package com.jonathancruzate.metamusetimeline;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** TimelineLog — tiny append-only file log in the app's private
 *  files dir, mirrored to logcat. Never logs the upload token,
 *  file contents, or any location data: file names, sizes, step
 *  names and typed errors only. */
public final class TimelineLog {
    private TimelineLog() {}

    private static final String TAG = "MuseTimeline";

    static synchronized void log(Context ctx, String where, String msg) {
        Log.i(TAG, where + ": " + msg);
        try {
            File f = new File(ctx.getFilesDir(), "timeline.log");
            String ts = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US)
                    .format(new Date());
            try (FileWriter w = new FileWriter(f, true)) {
                w.write(ts + " " + where + " " + msg + "\n");
            }
        } catch (Exception ignored) {}
    }

    static synchronized String tail(Context ctx, int maxChars) {
        try {
            File f = new File(ctx.getFilesDir(), "timeline.log");
            if (!f.exists()) return "";
            byte[] buf = new byte[(int) Math.min(f.length(), maxChars)];
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                in.skip(Math.max(0, f.length() - buf.length));
                int n = in.read(buf);
                return n > 0 ? new String(buf, 0, n, "UTF-8") : "";
            }
        } catch (Exception e) {
            return "";
        }
    }
}
