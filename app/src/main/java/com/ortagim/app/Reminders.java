package com.ortagim.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Hatırlatmaları saklar, kurar ve Türkçe zaman ifadelerini çözer. */
public class Reminders {

    public static synchronized JSONArray list(Context c) {
        try { return new JSONArray(Store.prefs(c).getString("reminders", "[]")); }
        catch (Exception e) { return new JSONArray(); }
    }

    private static void save(Context c, JSONArray a) {
        Store.prefs(c).edit().putString("reminders", a.toString()).apply();
    }

    public static synchronized void add(Context c, long when, String text) {
        int id = (int) (System.currentTimeMillis() & 0x7fffffff);
        try {
            JSONArray a = list(c);
            a.put(new JSONObject().put("id", id).put("when", when).put("text", text));
            save(c, a);
        } catch (Exception ignored) { }
        schedule(c, id, when, text);
    }

    public static synchronized void remove(Context c, int id) {
        JSONArray a = list(c), out = new JSONArray();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && o.optInt("id") != id) out.put(o);
        }
        save(c, out);
        AlarmManager am = c.getSystemService(AlarmManager.class);
        am.cancel(pi(c, id, ""));
    }

    public static void rescheduleAll(Context c) {
        JSONArray a = list(c);
        long now = System.currentTimeMillis();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            long when = Math.max(o.optLong("when"), now + 5000);
            schedule(c, o.optInt("id"), when, o.optString("text"));
        }
    }

    private static PendingIntent pi(Context c, int id, String text) {
        Intent i = new Intent(c, ReminderReceiver.class).putExtra("id", id).putExtra("text", text);
        return PendingIntent.getBroadcast(c, id, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void schedule(Context c, int id, long when, String text) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent p = pi(c, id, text);
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, p);
        } else {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, p);
        }
    }

    public static String human(long when) {
        Calendar now = Calendar.getInstance(), w = Calendar.getInstance();
        w.setTimeInMillis(when);
        String hm = new SimpleDateFormat("HH:mm", Store.TR).format(new Date(when));
        int dd = w.get(Calendar.DAY_OF_YEAR) - now.get(Calendar.DAY_OF_YEAR)
                + 365 * (w.get(Calendar.YEAR) - now.get(Calendar.YEAR));
        if (dd == 0) return "bugün " + hm;
        if (dd == 1) return "yarın " + hm;
        return new SimpleDateFormat("d MMMM HH:mm", Store.TR).format(new Date(when));
    }

    // ---- Türkçe zaman çözümleme ----

    public static class Parsed {
        public long when = -1;
        public String text = "";
    }

    private static final int U = Pattern.UNICODE_CHARACTER_CLASS | Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final String[][] NUMS = {
            {"yarım saat", "30 dakika"}, {"çeyrek saat", "15 dakika"}, {"bir buçuk saat", "90 dakika"},
            {"bir", "1"}, {"iki", "2"}, {"üç", "3"}, {"dört", "4"}, {"beş", "5"}, {"altı", "6"},
            {"yedi", "7"}, {"sekiz", "8"}, {"dokuz", "9"}, {"on", "10"}, {"yirmi", "20"},
            {"otuz", "30"}, {"kırk", "40"}, {"elli", "50"}};

    public static String normalize(String s) {
        String t = " " + s.toLowerCase(Store.TR) + " ";
        for (String[] p : NUMS) t = Pattern.compile("\\b" + p[0] + "\\b", U).matcher(t).replaceAll(p[1]);
        Matcher m = Pattern.compile("\\b([1-5]0) ([1-9])\\b", U).matcher(t);
        StringBuffer sb = new StringBuffer();
        while (m.find()) m.appendReplacement(sb, String.valueOf(Integer.parseInt(m.group(1)) + Integer.parseInt(m.group(2))));
        m.appendTail(sb);
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    private static final Pattern REL = Pattern.compile(
            "(?:(\\d+)\\s*saat\\s*)?(?:(\\d+)\\s*(dakika|dk|saniye|gün))?\\s*(?:sonra|içinde|geçince)", U);
    private static final Pattern ABS = Pattern.compile(
            "(yarın|bugün)?\\s*(sabah|öğle(?:n|den sonra)?|ikindi|akşam|gece)?\\s*saat\\s*(\\d{1,2})(?:[:.](\\d{2})| (\\d{2})\\b)?\\s*(buçuk\\w*)?(?:'?\\s*(?:de|da|te|ta)\\b)?", U);
    private static final Pattern TOMORROW = Pattern.compile("\\byarın\\b", U);

    /** "10 dakika sonra ilacımı hatırlat", "yarın saat 9'da toplantı" gibi cümleleri çözer. */
    public static Parsed parse(String said) {
        Parsed p = new Parsed();
        String s = normalize(said);
        Calendar c = Calendar.getInstance();
        c.set(Calendar.SECOND, 0);
        String rest = s;

        Matcher r = REL.matcher(s);
        boolean found = false;
        while (r.find()) {
            if (r.group(1) == null && r.group(2) == null) continue;
            long ms = 0;
            if (r.group(1) != null) ms += Long.parseLong(r.group(1)) * 3600_000L;
            if (r.group(2) != null) {
                long v = Long.parseLong(r.group(2));
                String unit = r.group(3);
                if (unit.startsWith("gün")) ms += v * 86_400_000L;
                else if (unit.startsWith("saniye")) ms += v * 1000L;
                else ms += v * 60_000L;
            }
            p.when = System.currentTimeMillis() + ms;
            rest = s.substring(0, r.start()) + " " + s.substring(r.end());
            found = true;
            break;
        }

        if (!found) {
            Matcher a = ABS.matcher(s);
            if (a.find()) {
                int hour = Integer.parseInt(a.group(3));
                int min = a.group(4) != null ? Integer.parseInt(a.group(4))
                        : a.group(5) != null ? Integer.parseInt(a.group(5))
                        : a.group(6) != null ? 30 : 0;
                String part = a.group(2);
                boolean tomorrow = "yarın".equals(a.group(1));
                if (part != null && hour < 12 && (part.startsWith("akşam") || part.startsWith("ikindi")
                        || part.startsWith("öğleden") || (part.startsWith("gece") && hour >= 7)
                        || (part.startsWith("öğle") && hour < 6))) hour += 12;
                if (hour > 23 || min > 59) return p;
                c.set(Calendar.HOUR_OF_DAY, hour);
                c.set(Calendar.MINUTE, min);
                if (tomorrow) c.add(Calendar.DAY_OF_YEAR, 1);
                else if (c.getTimeInMillis() <= System.currentTimeMillis()) {
                    if (part == null && hour < 12) {
                        c.set(Calendar.HOUR_OF_DAY, hour + 12);
                        if (c.getTimeInMillis() <= System.currentTimeMillis()) {
                            c.set(Calendar.HOUR_OF_DAY, hour);
                            c.add(Calendar.DAY_OF_YEAR, 1);
                        }
                    } else {
                        c.add(Calendar.DAY_OF_YEAR, 1);
                    }
                }
                p.when = c.getTimeInMillis();
                rest = s.substring(0, a.start()) + " " + s.substring(a.end());
            } else if (TOMORROW.matcher(s).find()) {
                c.add(Calendar.DAY_OF_YEAR, 1);
                c.set(Calendar.HOUR_OF_DAY, 9);
                c.set(Calendar.MINUTE, 0);
                p.when = c.getTimeInMillis();
                rest = TOMORROW.matcher(s).replaceAll(" ");
            }
        }

        String t = rest;
        String[] junk = {"hatırlat\\w*", "bana", "lütfen", "diye", "ortağım", "gardaş\\w*", "kanka", "bir de", "sabah", "akşam", "öğlen", "gece"};
        for (String j : junk) t = Pattern.compile("\\b" + j + "\\b", U).matcher(t).replaceAll(" ");
        t = t.replaceAll("\\s+", " ").trim();
        p.text = t.isEmpty() ? "Hatırlatma" : t;
        return p;
    }
}
