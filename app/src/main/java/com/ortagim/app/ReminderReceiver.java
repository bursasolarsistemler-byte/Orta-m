package com.ortagim.app;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

public class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        int id = i.getIntExtra("id", 0);
        String text = i.getStringExtra("text");
        if (text == null || text.isEmpty()) text = "Hatırlatma";
        Reminders.remove(c, id);
        Store.channels(c);

        Notification n = new Notification.Builder(c, "rem")
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("Ortağım hatırlatıyor")
                .setContentText(text)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(Store.cmdIntent(c, "", 20))
                .build();
        c.getSystemService(NotificationManager.class).notify(id, n);

        final PendingResult pr = goAsync();
        final Handler h = new Handler(Looper.getMainLooper());
        final Runnable end = () -> { try { pr.finish(); } catch (Exception ignored) { } };
        h.postDelayed(end, 25000);
        Speaker.get(c).say("Gardaşım, hatırlatma var: " + text + ". Unutma ha!", () -> {
            h.removeCallbacks(end);
            end.run();
        });
    }
}
