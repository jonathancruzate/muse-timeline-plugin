package com.jonathancruzate.metamusetimeline;

import android.content.Context;
import android.content.SharedPreferences;

/** TimelineStore — all plugin state. Every write is commit():
 *  an apply() loss across process deaths caused a real
 *  snapshot-staleness defect in the Duo plugin (2026-11-22);
 *  do not regress. */
public final class TimelineStore {
    private TimelineStore() {}

    private static final String PREFS = "timeline_store";
    static final String K_FOLDER_URI = "folder_uri";
    static final String K_UPLOAD_URL = "upload_url";
    static final String K_UPLOAD_TOKEN = "upload_token";
    static final String K_AUTO_ENABLED = "auto_enabled";
    static final String K_INTERVAL_DAYS = "interval_days";
    static final String K_LAST_EXPORT_AT = "last_export_at";
    static final String K_LAST_UPLOAD_AT = "last_upload_at";
    static final String K_LAST_FILE = "last_file";
    static final String K_LAST_SIZE = "last_size";
    static final String K_LAST_SHA = "last_sha256";
    static final String K_LAST_STATUS = "last_status";

    static final String DEFAULT_UPLOAD_URL = "http://100.85.53.70:8799/upload";
    static final long DEFAULT_INTERVAL_DAYS = 3;

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String getString(Context ctx, String key, String def) {
        return prefs(ctx).getString(key, def);
    }

    static long getLong(Context ctx, String key, long def) {
        return prefs(ctx).getLong(key, def);
    }

    static boolean getBool(Context ctx, String key, boolean def) {
        return prefs(ctx).getBoolean(key, def);
    }

    static void put(Context ctx, String key, String value) {
        prefs(ctx).edit().putString(key, value).commit();
    }

    static void put(Context ctx, String key, long value) {
        prefs(ctx).edit().putLong(key, value).commit();
    }

    static void put(Context ctx, String key, boolean value) {
        prefs(ctx).edit().putBoolean(key, value).commit();
    }

    static void recordStatus(Context ctx, String status) {
        put(ctx, K_LAST_STATUS, status);
        TimelineLog.log(ctx, "STORE", "status=" + status);
    }
}
