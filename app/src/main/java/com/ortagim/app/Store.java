package com.ortagim.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Gelen mesajlar, ayarlar ve bildirim kanalları. */
public class Store {
    public static final Locale TR = new Locale("tr", "TR");
    public static final String DEFAULT_VOICE = "TjttUIReS7ilMpFyC37H"; // Mustafa

    public static class Msg {
        public String pkg, app, sender, text, key;
        public long time;
        public boolean read;
        public Notification.Action reply;
    }

    private static final List<Msg> msgs = new ArrayList<>();
    public static Msg target; // en son okunan / bahsedilen mesaj

    public static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("ortagim", Context.MODE_PRIVATE);
    }

    public static synchronized void add(Msg m) {
        msgs.add(m);
        while (msgs.size() > 40) msgs.remove(0);
    }

    public static synchronized List<Msg> unread() {
        List<Msg> out = new ArrayList<>();
        for (Msg m : msgs) if (!m.read) out.add(m);
        return out;
    }

    public static synchronized Msg last() {
        return msgs.isEmpty() ? null : msgs.get(msgs.size() - 1);
    }

    public static synchronized Msg lastReplyable() {
        if (target != null && target.reply != null) return target;
        for (int i = msgs.size() - 1; i >= 0; i--) if (msgs.get(i).reply != null) return msgs.get(i);
        return null;
    }

    /** Söylenen cümlede adı geçen gönderene ait son cevaplanabilir mesaj. */
    public static synchronized Msg findBySender(String said) {
        String s = said.toLowerCase(TR);
        for (int i = msgs.size() - 1; i >= 0; i--) {
            Msg m = msgs.get(i);
            if (m.reply == null || m.sender == null) continue;
            String first = m.sender.toLowerCase(TR).split("[\\s:]+")[0];
            if (first.length() >= 3 && s.contains(first)) return m;
        }
        return null;
    }

    public static boolean sendReply(Context c, Msg m, String text) {
        try {
            Notification.Action a = m.reply;
            RemoteInput[] ris = a.getRemoteInputs();
            Intent i = new Intent();
            Bundle b = new Bundle();
            for (RemoteInput ri : ris) b.putCharSequence(ri.getResultKey(), text);
            RemoteInput.addResultsToIntent(ris, i, b);
            a.actionIntent.send(c, 0, i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static void channels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel msg = new NotificationChannel("msg", "Mesaj haberleri", NotificationManager.IMPORTANCE_LOW);
        NotificationChannel rem = new NotificationChannel("rem", "Hatırlatmalar", NotificationManager.IMPORTANCE_HIGH);
        nm.createNotificationChannel(msg);
        nm.createNotificationChannel(rem);
    }

    public static PendingIntent cmdIntent(Context c, String cmd, int req) {
        Intent i = new Intent(c, MainActivity.class).putExtra("cmd", cmd)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
