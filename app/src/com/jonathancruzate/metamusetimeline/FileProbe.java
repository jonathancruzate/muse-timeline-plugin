package com.jonathancruzate.metamusetimeline;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * FileProbe — finds Timeline export files in the user-granted
 * folder (a persisted SAF tree grant the user makes once, to the
 * folder he picks as the export destination in the system flow)
 * and copies the newest one into the app's cache so the uploader
 * can stream it and hash it. Framework-only: DocumentsContract
 * directly, no AndroidX.
 */
public final class FileProbe {
    private FileProbe() {}

    public static final class Found {
        public final String name;
        public final long size;
        public final long lastModified;
        public final Uri uri;

        Found(String name, long size, long lastModified, Uri uri) {
            this.name = name;
            this.size = size;
            this.lastModified = lastModified;
            this.uri = uri;
        }
    }

    static boolean folderGranted(Context ctx) {
        String uri = TimelineStore.getString(ctx, TimelineStore.K_FOLDER_URI, null);
        if (uri == null) return false;
        for (android.content.UriPermission p : ctx.getContentResolver()
                .getPersistedUriPermissions()) {
            if (p.getUri().toString().equals(uri) && p.isReadPermission()) return true;
        }
        return false;
    }

    static Found findLatest(Context ctx) {
        String uriStr = TimelineStore.getString(ctx, TimelineStore.K_FOLDER_URI, null);
        if (uriStr == null) return null;
        Uri tree = Uri.parse(uriStr);
        String treeDocId;
        try {
            treeDocId = DocumentsContract.getTreeDocumentId(tree);
        } catch (Exception e) {
            return null;
        }
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeDocId);
        String[] cols = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_MIME_TYPE};
        Found best = null;
        try (Cursor c = ctx.getContentResolver().query(children, cols, null, null, null)) {
            if (c == null) return null;
            while (c.moveToNext()) {
                String name = c.getString(1);
                String mime = c.getString(4);
                if (name == null || DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    continue;
                }
                String low = name.toLowerCase(Locale.US);
                if (!low.endsWith(".json")) continue;
                if (!(low.contains("timeline") || low.contains("location-history")
                        || low.contains("location_history"))) continue;
                long lm = c.isNull(3) ? 0 : c.getLong(3);
                long size = c.isNull(2) ? -1 : c.getLong(2);
                if (best == null || lm > best.lastModified) {
                    Uri docUri = DocumentsContract.buildDocumentUriUsingTree(tree,
                            c.getString(0));
                    best = new Found(name, size, lm, docUri);
                }
            }
        } catch (Exception e) {
            TimelineLog.log(ctx, "PROBE", "list failed: " + e.getClass().getSimpleName());
            return null;
        }
        return best;
    }

    /** Copy a found file into cache; returns {file, sha256}. */
    static String[] copyToCache(Context ctx, Found found) throws Exception {
        File out = new File(ctx.getCacheDir(), "timeline-export.json");
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = ctx.getContentResolver().openInputStream(found.uri);
             OutputStream os = new FileOutputStream(out)) {
            if (in == null) throw new IllegalStateException("openInputStream null");
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                os.write(buf, 0, n);
                md.update(buf, 0, n);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return new String[]{out.getAbsolutePath(), sb.toString()};
    }

    static void takeTreeGrant(Context ctx, Uri uri) {
        ctx.getContentResolver().takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION);
        TimelineStore.put(ctx, TimelineStore.K_FOLDER_URI, uri.toString());
    }
}
