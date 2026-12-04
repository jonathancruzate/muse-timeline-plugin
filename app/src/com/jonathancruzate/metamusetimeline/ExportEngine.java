package com.jonathancruzate.metamusetimeline;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;
import android.view.accessibility.AccessibilityManager;

import java.io.File;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * ExportEngine — the plugin's command surface. Ops:
 *   timeline_status  coverage + grants + last run state (JSON)
 *   timeline_export  run the UI export once (needs unlocked phone)
 *   timeline_upload  upload the newest export in the granted folder
 *   timeline_sync    export, then upload
 * Every failure is a typed error string; nothing throws upward.
 */
public final class ExportEngine {
    private ExportEngine() {}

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

    static boolean a11yEnabled(Context ctx) {
        try {
            AccessibilityManager am = (AccessibilityManager)
                    ctx.getSystemService(Context.ACCESSIBILITY_SERVICE);
            if (am == null) return false;
            List<AccessibilityServiceInfo> list =
                    am.getEnabledAccessibilityServiceList(
                            AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
            ComponentName mine = new ComponentName(ctx, TimelineA11yService.class);
            for (AccessibilityServiceInfo info : list) {
                if (info.getResolveInfo() != null
                        && info.getResolveInfo().serviceInfo != null
                        && mine.flattenToString().equals(
                                new ComponentName(
                                        info.getResolveInfo().serviceInfo.packageName,
                                        info.getResolveInfo().serviceInfo.name)
                                        .flattenToString())) {
                    return true;
                }
            }
        } catch (Exception ignored) {}
        // Fallback: the secure setting string.
        try {
            String enabled = Settings.Secure.getString(ctx.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return enabled != null && enabled.contains(ctx.getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    static boolean screenLocked(Context ctx) {
        KeyguardManager km = (KeyguardManager)
                ctx.getSystemService(Context.KEYGUARD_SERVICE);
        return km != null && km.isKeyguardLocked();
    }

    static Result execute(Context ctx, String op, String arg) {
        if (op == null) return new Result(false, "", "no_op");
        switch (op) {
            case "timeline_status":
                return new Result(true, statusJson(ctx), null);
            case "timeline_export":
                return doExport(ctx);
            case "timeline_upload":
                return doUpload(ctx);
            case "timeline_sync": {
                Result e = doExport(ctx);
                if (!e.ok) return e;
                Result u = doUpload(ctx);
                if (!u.ok) return u;
                return new Result(true, e.out + "; " + u.out, null);
            }
            default:
                return new Result(false, "", "unknown_op: " + op);
        }
    }

    static String statusJson(Context ctx) {
        FileProbe.Found f = FileProbe.findLatest(ctx);
        StringBuilder sb = new StringBuilder();
        sb.append("{");
        sb.append("\"a11y_enabled\":").append(a11yEnabled(ctx)).append(",");
        sb.append("\"a11y_connected\":").append(TimelineA11yService.isConnected()).append(",");
        sb.append("\"folder_granted\":").append(FileProbe.folderGranted(ctx)).append(",");
        sb.append("\"auto_enabled\":").append(TimelineStore.getBool(ctx,
                TimelineStore.K_AUTO_ENABLED, false)).append(",");
        sb.append("\"interval_days\":").append(TimelineStore.getLong(ctx,
                TimelineStore.K_INTERVAL_DAYS,
                TimelineStore.DEFAULT_INTERVAL_DAYS)).append(",");
        sb.append("\"last_export_at\":").append(TimelineStore.getLong(ctx,
                TimelineStore.K_LAST_EXPORT_AT, 0)).append(",");
        sb.append("\"last_upload_at\":").append(TimelineStore.getLong(ctx,
                TimelineStore.K_LAST_UPLOAD_AT, 0)).append(",");
        sb.append("\"last_file\":").append(jsonStr(TimelineStore.getString(ctx,
                TimelineStore.K_LAST_FILE, null))).append(",");
        sb.append("\"last_size\":").append(TimelineStore.getLong(ctx,
                TimelineStore.K_LAST_SIZE, 0)).append(",");
        sb.append("\"last_sha256\":").append(jsonStr(TimelineStore.getString(ctx,
                TimelineStore.K_LAST_SHA, null))).append(",");
        sb.append("\"last_status\":").append(jsonStr(TimelineStore.getString(ctx,
                TimelineStore.K_LAST_STATUS, null))).append(",");
        if (f == null) {
            sb.append("\"folder_latest\":null");
        } else {
            sb.append("\"folder_latest\":{\"name\":").append(jsonStr(f.name))
              .append(",\"size\":").append(f.size)
              .append(",\"modified\":").append(f.lastModified).append("}");
        }
        sb.append("}");
        return sb.toString();
    }

    private static String jsonStr(String s) {
        if (s == null) return "null";
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    static Result doExport(Context ctx) {
        if (!a11yEnabled(ctx) && !TimelineA11yService.isConnected()) {
            return new Result(false, "", "accessibility_not_enabled: enable the "
                    + "Muse Timeline export driver in Settings > Accessibility");
        }
        if (!FileProbe.folderGranted(ctx)) {
            return new Result(false, "", "folder_not_granted: grant the export "
                    + "folder in Muse Timeline settings first (pick the folder "
                    + "you save Timeline exports to)");
        }
        if (screenLocked(ctx)) {
            return new Result(false, "", "screen_locked: unlock the phone and retry");
        }
        final CountDownLatch latch = new CountDownLatch(1);
        final Result[] slot = new Result[1];
        boolean started = TimelineA11yService.requestExport((ok, out, error) -> {
            slot[0] = new Result(ok, out, error);
            latch.countDown();
        });
        if (!started) {
            return new Result(false, "", "export_in_progress");
        }
        try {
            if (!latch.await(300, TimeUnit.SECONDS)) {
                return new Result(false, "", "export_timeout: automation did not "
                        + "finish within 300s");
            }
        } catch (InterruptedException e) {
            return new Result(false, "", "interrupted");
        }
        return slot[0];
    }

    static Result doUpload(Context ctx) {
        FileProbe.Found f = FileProbe.findLatest(ctx);
        if (f == null) {
            return new Result(false, "", "no_export_found: no Timeline export file "
                    + "in the granted folder");
        }
        try {
            String[] copied = FileProbe.copyToCache(ctx, f);
            File file = new File(copied[0]);
            String sha = copied[1];
            TimelineStore.put(ctx, TimelineStore.K_LAST_SHA, sha);
            TimelineStore.put(ctx, TimelineStore.K_LAST_FILE, f.name);
            TimelineStore.put(ctx, TimelineStore.K_LAST_SIZE, file.length());
            Uploader.Result r = Uploader.upload(ctx, file, sha, f.name);
            if (!r.ok) return new Result(false, "", r.error);
            return new Result(true, "uploaded " + f.name + " sha256=" + sha, null);
        } catch (Exception e) {
            return new Result(false, "", "upload_prepare_failed: "
                    + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /** Auto-export gate: enabled, due, unlocked. Used by the
     *  USER_PRESENT watcher in TimelineService. */
    static boolean autoDue(Context ctx) {
        if (!TimelineStore.getBool(ctx, TimelineStore.K_AUTO_ENABLED, false)) {
            return false;
        }
        long last = TimelineStore.getLong(ctx, TimelineStore.K_LAST_EXPORT_AT, 0);
        long intervalMs = TimelineStore.getLong(ctx, TimelineStore.K_INTERVAL_DAYS,
                TimelineStore.DEFAULT_INTERVAL_DAYS) * 86_400_000L;
        return System.currentTimeMillis() - last >= intervalMs;
    }
}
