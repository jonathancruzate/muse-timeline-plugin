package com.jonathancruzate.metamusetimeline;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * MainActivity — the plugin's settings/status screen. No launcher
 * entry (plugin drawer rule): opened from Device Assistance's
 * Plugins section via the OPEN_SETTINGS action. Everything the
 * plugin needs from the user happens here, once:
 *   1. grant the folder Timeline exports are saved to,
 *   2. enable the accessibility export driver,
 *   3. paste the upload token,
 *   4. optionally turn on auto-export.
 */
public class MainActivity extends Activity {

    private static final int REQ_FOLDER = 1;

    private TextView status;
    private EditText urlField;
    private EditText tokenField;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            startForegroundService(new Intent(this, TimelineService.class));
        } catch (Exception ignored) {}

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 48, 48, 48);

        TextView title = new TextView(this);
        title.setText("Muse Timeline");
        title.setTextSize(24);
        root.addView(title);

        TextView blurb = new TextView(this);
        blurb.setText("Automates your Google Maps Timeline export and sends it "
                + "to Muse, where it is imported into your location history. "
                + "Setup is four one-time steps below.");
        root.addView(blurb);

        status = new TextView(this);
        root.addView(status);

        root.addView(button("1. Grant export folder", v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i, REQ_FOLDER);
        }));

        root.addView(button("2. Enable accessibility export driver", v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))));

        urlField = new EditText(this);
        urlField.setHint("Upload URL");
        urlField.setText(TimelineStore.getString(this, TimelineStore.K_UPLOAD_URL,
                TimelineStore.DEFAULT_UPLOAD_URL));
        root.addView(urlField);

        tokenField = new EditText(this);
        tokenField.setHint("3. Upload token (from Muse)");
        String tok = TimelineStore.getString(this,
                TimelineStore.K_UPLOAD_TOKEN, "");
        tokenField.setText(tok);
        root.addView(tokenField);

        root.addView(button("Save upload settings", v -> {
            TimelineStore.put(this, TimelineStore.K_UPLOAD_URL,
                    urlField.getText().toString().trim());
            TimelineStore.put(this, TimelineStore.K_UPLOAD_TOKEN,
                    tokenField.getText().toString().trim());
            refresh();
        }));

        root.addView(button("4. Toggle auto-export (every 3 days, on unlock)", v -> {
            boolean cur = TimelineStore.getBool(this,
                    TimelineStore.K_AUTO_ENABLED, false);
            TimelineStore.put(this, TimelineStore.K_AUTO_ENABLED, !cur);
            refresh();
        }));

        root.addView(button("Export now", v -> runOp("timeline_export")));
        root.addView(button("Upload latest export", v -> runOp("timeline_upload")));
        root.addView(button("Sync now (export + upload)", v -> runOp("timeline_sync")));
        root.addView(button("Refresh status", v -> refresh()));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        refresh();
    }

    private Button button(String label, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(label);
        b.setOnClickListener(onClick);
        return b;
    }

    private void runOp(String op) {
        status.setText("Running " + op + "...");
        new Thread(() -> {
            ExportEngine.Result r = ExportEngine.execute(
                    getApplicationContext(), op, null);
            runOnUiThread(() -> {
                TimelineStore.recordStatus(this, r.ok ? op + " ok"
                        : op + " failed: " + r.error);
                refresh();
            });
        }).start();
    }

    private void refresh() {
        new Thread(() -> {
            String s = ExportEngine.statusJson(getApplicationContext());
            String log = TimelineLog.tail(getApplicationContext(), 1200);
            runOnUiThread(() -> status.setText("\nStatus: " + s
                    + "\n\nRecent log:\n" + log));
        }).start();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_FOLDER && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri != null) {
                FileProbe.takeTreeGrant(this, uri);
                TimelineStore.recordStatus(this, "folder_granted");
            }
        }
        refresh();
    }
}
