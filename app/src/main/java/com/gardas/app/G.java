package com.gardas.app;

import android.app.Notification;
import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Ortak ayarlar, durum, notlar, sohbet kaydı ve gelen mesajlar. */
public final class G {
    private G() { }

    public static final Locale TR = new Locale("tr", "TR");

    public static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences("gardas", Context.MODE_PRIVATE);
    }

    /** Manuel açma/kapama: kapalıyken mikrofon tamamen kapalı. */
    public static boolean power(Context c) { return p(c).getBoolean("power", false); }
    public static void setPower(Context c, boolean on) { p(c).edit().putBoolean("power", on).apply(); }

    /** Sesle aktif / devre dışı. Devre dışıyken sadece "gardaş aktif ol" duyar. */
    public static boolean active(Context c) { return p(c).getBoolean("active", true); }
    public static void setActive(Context c, boolean on) { p(c).edit().putBoolean("active", on).apply(); }

    public static String key(Context c) { return p(c).getString("gemini_key", "").trim(); }

    // ---------------- Gelen WhatsApp mesajları ----------------
    public static class Msg {
        public String sender, text, app;
        public long time;
        public Notification.Action reply;
        public boolean read;
    }

    public static final List<Msg> msgs = Collections.synchronizedList(new ArrayList<>());

    public static void addMsg(Msg m) {
        synchronized (msgs) {
            msgs.add(m);
            while (msgs.size() > 40) msgs.remove(0);
        }
    }

    public static Msg lastMsg() {
        synchronized (msgs) { return msgs.isEmpty() ? null : msgs.get(msgs.size() - 1); }
    }

    /** İsme göre en son mesajı bulur ("ahmet" -> "Ahmet Yılmaz"). */
    public static Msg findSender(String name) {
        if (name == null) return null;
        String n = name.toLowerCase(TR).trim();
        if (n.isEmpty()) return null;
        synchronized (msgs) {
            for (int i = msgs.size() - 1; i >= 0; i--) {
                Msg m = msgs.get(i);
                String s = m.sender.toLowerCase(TR);
                if (s.startsWith(n) || s.contains(" " + n) || n.startsWith(s)) return m;
            }
        }
        return null;
    }

    public static List<Msg> unread() {
        List<Msg> out = new ArrayList<>();
        synchronized (msgs) { for (Msg m : msgs) if (!m.read) out.add(m); }
        return out;
    }

    // ---------------- Dosya yardımcıları ----------------
    public static synchronized JSONArray readArr(Context c, String name) {
        try (InputStream in = new FileInputStream(new File(c.getFilesDir(), name))) {
            return new JSONArray(readAll(in));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    public static synchronized void writeArr(Context c, String name, JSONArray a) {
        try (OutputStream o = new FileOutputStream(new File(c.getFilesDir(), name))) {
            o.write(a.toString().getBytes("UTF-8"));
        } catch (Exception ignored) { }
    }

    public static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) bo.write(b, 0, n);
        in.close();
        return bo.toString("UTF-8");
    }

    // ---------------- Notlar ----------------
    public static void addNote(Context c, String text) {
        JSONArray a = readArr(c, "notes.json");
        try { a.put(new JSONObject().put("t", text).put("d", System.currentTimeMillis())); } catch (Exception ignored) { }
        writeArr(c, "notes.json", a);
    }

    public static JSONArray notes(Context c) { return readArr(c, "notes.json"); }

    public static void removeNote(Context c, int i) {
        JSONArray a = readArr(c, "notes.json");
        if (i >= 0 && i < a.length()) { a.remove(i); writeArr(c, "notes.json", a); }
    }

    public static void clearNotes(Context c) { writeArr(c, "notes.json", new JSONArray()); }

    // ---------------- Sohbet kaydı (ekranda görünen) ----------------
    public static void addLog(Context c, String who, String text) {
        JSONArray a = readArr(c, "chat.json");
        try { a.put(new JSONObject().put("w", who).put("t", text)); } catch (Exception ignored) { }
        while (a.length() > 80) a.remove(0);
        writeArr(c, "chat.json", a);
    }

    public static JSONArray log(Context c) { return readArr(c, "chat.json"); }

    public static void clearLog(Context c) { writeArr(c, "chat.json", new JSONArray()); }
}
