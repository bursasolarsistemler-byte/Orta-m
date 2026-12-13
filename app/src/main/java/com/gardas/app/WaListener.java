package com.gardas.app;

import android.app.Notification;
import android.app.RemoteInput;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** Sadece WhatsApp bildirimlerini dinler; başka hiçbir uygulamaya bakmaz. */
public class WaListener extends NotificationListenerService {
    private static final Pattern NOISE = Pattern.compile(
            "(?i)(\\d+\\s+(yeni\\s+)?mesaj|new messages|checking for new|yeni mesajlar kontrol|web .*aktif|is currently active|arıyor|calling|incoming call|gelen arama|cevapsız|missed)");

    private final Map<String, String> lastSig = new HashMap<>();
    private final Handler h = new Handler(Looper.getMainLooper());
    private int pendingCount = 0;
    private G.Msg pendingLast;
    private final Runnable announce = () -> {
        int n = pendingCount;
        G.Msg m = pendingLast;
        pendingCount = 0;
        pendingLast = null;
        if (m != null) Core.get(this).onMessage(m, n);
    };

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try { handle(sbn); } catch (Throwable ignored) { }
    }

    private void handle(StatusBarNotification sbn) {
        String pkg = sbn.getPackageName();
        if (!"com.whatsapp".equals(pkg) && !"com.whatsapp.w4b".equals(pkg)) return;
        Notification n = sbn.getNotification();
        if (n == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0 || sbn.isOngoing()) return;

        Bundle ex = n.extras;
        CharSequence title = ex.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence text = ex.getCharSequence(Notification.EXTRA_TEXT);
        String sender = title != null ? title.toString() : "";
        String body = text != null ? text.toString() : "";
        Parcelable[] arr = ex.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (arr != null && arr.length > 0 && arr[arr.length - 1] instanceof Bundle) {
            CharSequence t = ((Bundle) arr[arr.length - 1]).getCharSequence("text");
            if (t != null) body = t.toString();
        }
        if (body.trim().isEmpty() || NOISE.matcher(body).find()) return;

        String sig = sender + "|" + body;
        if (sig.equals(lastSig.get(sbn.getKey()))) return;
        lastSig.put(sbn.getKey(), sig);
        if (lastSig.size() > 200) lastSig.clear();

        G.Msg m = new G.Msg();
        m.app = "WhatsApp";
        m.sender = sender.isEmpty() ? "Biri" : sender;
        m.text = body;
        m.time = System.currentTimeMillis();
        m.reply = findReply(n);
        G.addMsg(m);

        pendingCount++;
        pendingLast = m;
        h.removeCallbacks(announce);
        h.postDelayed(announce, 1500);
    }

    private Notification.Action findReply(Notification n) {
        if (n.actions != null) for (Notification.Action a : n.actions) if (hasInput(a)) return a;
        try {
            Notification.WearableExtender we = new Notification.WearableExtender(n);
            for (Notification.Action a : we.getActions()) if (hasInput(a)) return a;
        } catch (Exception ignored) { }
        return null;
    }

    private static boolean hasInput(Notification.Action a) {
        RemoteInput[] r = a.getRemoteInputs();
        return r != null && r.length > 0 && a.actionIntent != null;
    }
}
