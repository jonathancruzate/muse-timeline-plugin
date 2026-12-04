package com.jonathancruzate.metamusetimeline;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Bundle;

/**
 * TimelineCommandActivity — the plugin's no-UI command trampoline,
 * the family's proven shape (same extras contract as the Duo
 * plugin): {op, arg, nonce, reply PendingIntent} in, and the reply
 * carries {nonce, ok, out, error}. Guarded by the signature-level
 * COMMANDS permission. The host's future TimelineRouter uses this
 * (or the TimelineService intent) to route relay timeline_* verbs.
 */
public class TimelineCommandActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent in = getIntent();
        final String op = in == null ? null : in.getStringExtra("op");
        final String arg = in == null ? null : in.getStringExtra("arg");
        final String nonce = in == null ? null : in.getStringExtra("nonce");
        final PendingIntent reply =
                in == null ? null : in.getParcelableExtra("reply");
        if (op == null) {
            finish();
            return;
        }
        new Thread(() -> {
            ExportEngine.Result r;
            try {
                r = ExportEngine.execute(getApplicationContext(), op, arg);
            } catch (Exception e) {
                r = new ExportEngine.Result(false, "",
                        "engine_error: " + e.getClass().getSimpleName());
            }
            if (reply != null) {
                Intent fill = new Intent();
                fill.putExtra("nonce", nonce);
                fill.putExtra("ok", r.ok);
                if (r.out != null) fill.putExtra("out", r.out);
                if (r.error != null) fill.putExtra("error", r.error);
                try {
                    reply.send(getApplicationContext(), 0, fill);
                } catch (Exception ignored) {}
            }
            finish();
        }).start();
    }
}
