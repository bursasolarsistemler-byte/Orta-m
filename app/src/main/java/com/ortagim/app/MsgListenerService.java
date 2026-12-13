package com.ortagim.app;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.RemoteInput;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Mesaj bildirimlerini yakalar, saklar ve sesli haber verir. */
public class MsgListenerService extends NotificationListenerService {
    // Sadece bu uygulamalar dinlenir. Banka vb. hiçbir uygulamaya bakılmaz.
    private static final Set<String> MSG_APPS = new HashSet<>(Arrays.asList(
            "com.whatsapp", "com.whatsapp.w4b",
            "com.instagram.android", "com.instagram.lite",
            "com.facebook.katana", "com.facebook.lite", "com.facebook.orca", "com.facebook.mlite"));

    private static final Pattern NOISE = Pattern.compile(
            "(?i)(\\d+\\s+(yeni\\s+)?mesaj|new messages|checking for new|yeni mesajlar kontrol|web .*aktif|is currently active|arıyor|calling|incoming call|gelen arama|cevapsız)");

    private final Map<String, String> lastSig = new HashMap<>();
    private final Handler h = new Handler(Looper.getMainLooper());
    private int pendingCount = 0;
    private Store.Msg pendingLast;
    private final Runnable announce = this::announceNow;

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try { handle(sbn); } catch (Throwable ignored) { }
    }

    private void handle(StatusBarNotification sbn) {
        String pkg = sbn.getPackageName();
        if (pkg.equals(getPackageName())) return;
        Notification n = sbn.getNotification();
        if (n == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0 || sbn.isOngoing()) return;
        if (!MSG_APPS.contains(pkg)) return;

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

        Store.Msg m = new Store.Msg();
        m.pkg = pkg;
        m.app = appLabel(pkg);
        m.sender = sender.isEmpty() ? m.app : sender;
        m.text = body;
        m.key = sbn.getKey();
        m.time = System.currentTimeMillis();
        m.reply = findReply(n);
        Store.add(m);

        if (!Store.prefs(this).getBoolean("announce", true)) return;
        pendingCount++;
        pendingLast = m;
        h.removeCallbacks(announce);
        h.postDelayed(announce, 1500);
    }

    private void announceNow() {
        int count = pendingCount;
        Store.Msg m = pendingLast;
        pendingCount = 0;
        pendingLast = null;
        if (m == null) return;

        String say;
        if (count > 1) {
            say = "Gardaşım, " + count + " yeni mesaj var. Oku dersen okurum.";
        } else if (Store.prefs(this).getBoolean("read_content", false)) {
            say = "Gardaşım, " + m.sender + " yazmış: " + m.text;
        } else {
            say = "Gardaşım, " + m.app + " mesajı var. Gönderen " + m.sender + ". Oku dersen okurum.";
        }
        postNotice(m, count);
        if (quietNow()) return;
        Assistant.get(this).announce(say);
    }

    /** Sessiz mod veya rahatsız etmeyin açıksa konuşma. */
    private boolean quietNow() {
        try {
            if (getCurrentInterruptionFilter() > NotificationListenerService.INTERRUPTION_FILTER_ALL) return true;
            AudioManager am = getSystemService(AudioManager.class);
            return am != null && am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL;
        } catch (Exception e) {
            return false;
        }
    }

    private void postNotice(Store.Msg m, int count) {
        Notification.Builder b = new Notification.Builder(this, "msg")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle(count > 1 ? count + " yeni mesaj" : m.sender + " (" + m.app + ")")
                .setContentText("Ortağım okusun mu?")
                .setAutoCancel(true)
                .setContentIntent(Store.cmdIntent(this, "", 10))
                .addAction(new Notification.Action.Builder(null, "Oku", Store.cmdIntent(this, "oku", 11)).build());
        if (m.reply != null) {
            b.addAction(new Notification.Action.Builder(null, "Sesle cevapla", Store.cmdIntent(this, "cevapla", 12)).build());
        }
        getSystemService(NotificationManager.class).notify(1001, b.build());
    }

    private Notification.Action findReply(Notification n) {
        if (n.actions != null) {
            for (Notification.Action a : n.actions) if (hasInput(a)) return a;
        }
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

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return pm.getApplicationLabel(ai).toString();
        } catch (Exception e) {
            return pkg;
        }
    }
}
