package com.cortex.cortexapp8824;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

public final class NotifyHelper {
    private NotifyHelper() {}

    public static void show(Context ctx, String title, String body) {
        NotifyReceiver.showNow(ctx, title, body);
    }

    public static void scheduleOnce(Context ctx, String title, String body, long delayMinutes) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(ctx, NotifyReceiver.class);
            i.putExtra("title", title);
            i.putExtra("body", body);
            int pFlags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, (int) (System.currentTimeMillis() & 0xFFFF), i, pFlags);
            long triggerAt = System.currentTimeMillis() + Math.max(1L, delayMinutes) * 60000L;
            am.set(AlarmManager.RTC_WAKEUP, triggerAt, pi);
        } catch (Throwable ignored) {}
    }

    public static void schedulePeriodic(Context ctx, String title, String body, long intervalHours) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(ctx, NotifyReceiver.class);
            i.putExtra("title", title);
            i.putExtra("body", body);
            int pFlags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, 7701, i, pFlags);
            long intervalMs = Math.max(1L, intervalHours) * 3600000L;
            am.setInexactRepeating(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + intervalMs, intervalMs, pi);
        } catch (Throwable ignored) {}
    }
}
