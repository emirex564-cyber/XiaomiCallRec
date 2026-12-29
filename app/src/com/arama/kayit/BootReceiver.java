package com.arama.kayit;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            Engine.init(context);
            if (!Engine.prefs(context).getBoolean("enabled", true)) return;
            Intent svc = new Intent(context, CallWatcherService.class);
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(svc);
            else context.startService(svc);
            Engine.log("Boot: servis başlatıldı");
        } catch (Throwable ignored) {}
        try {
            new Thread(new Runnable() {
                public void run() { Engine.startWatchdog(); }
            }).start();
        } catch (Throwable ignored) {}
    }
}
