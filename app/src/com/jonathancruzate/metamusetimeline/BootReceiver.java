package com.jonathancruzate.metamusetimeline;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** BootReceiver — restart the plugin service after a reboot. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            context.startForegroundService(
                    new Intent(context, TimelineService.class));
        } catch (Exception e) {
            TimelineLog.log(context, "BOOT", "service start failed: "
                    + e.getClass().getSimpleName());
        }
    }
}
