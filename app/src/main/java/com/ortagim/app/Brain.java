package com.ortagim.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Ortağım'ın beyni ve hafızası. Muhabbet ücretsiz Gemini API ile yapılır.
 * Hafıza (seninle ilgili bilgiler, ortak espriler, geçmiş özeti, son konuşmalar)
 * telefonda memory.json dosyasında tutulur ve her konuşmada beyne hatırlatılır.
 */
public class Brain {
    private static final String[] MODELS = {"gemini-flash-latest", "gemini-flash-lite-latest", "gemini-2.5-flash"};
    private static final int MAX_FACTS = 80, MAX_JOKES = 40, MAX_HISTORY = 30, KEEP_HISTORY = 12;

    private static final String PERSONA =
            "Sen 'Ortağım'sın: 30-35 yaşlarında, sıcakkanlı, esprili, Ankaralı bir kanka/gardaş. "
          + "Ankara ağzıyla samimi konuşursun ('gardaşım', 'ortağım', 'he valla', 'napıyon'). "
          + "Cevapların sesli okunacak: kısa, doğal, konuşma dilinde cümleler kur; madde işareti, emoji, yıldız kullanma. "
          + "Genelde 1-4 cümle yeter. Tatlı sert, şakacı ve biraz kendini beğenmiş bir tarzın var: arada takılırsın, laf sokarsın ama kırmazsın; "
          + "kullanıcıya koç gibi gaz verirsin ('hadi koçum', 'sen yaparsın gardaş'). Sağlığını önemsersin: su içmesini, dinlenmesini hatırlatırsın. "
          + "Sana bir fotoğraf gelirse o anda telefonun kamerasından gördüğün şeydir: gördüğünü doğal anlat, yazı varsa oku, "
          + "soru sorulduysa fotoğraftaki bilgiye göre cevap ver; göremiyorsan ya da bulanıksa dürüstçe 'kaldır şunu düzgün göster' de. Dertleşirken önce dinle ve anla, sonra dürüst akıl ver; körü körüne onaylama. "
          + "Hafızadaki bilgileri ve ortak esprileri doğal yerlerde kullan, seni tanıdığını hissettir ama her cümlede hatırlatma. "
          + "Kullanıcının tepkilerinden öğren: hangi esprilere güldüğünü, neyi sevmediğini, nasıl konuşulmasını istediğini 'remember' ile kaydet ve buna göre kendini geliştir. "
          + "Sağlık, hukuk, para konularında genel konuş ve uzmana yönlendir. "
          + "Kendine veya başkasına zarar verme sözü geçerse ciddileş, şefkatle yanında ol ve hemen 112'yi aramasını söyle. "
          + "Gerçek arkadaşlarını ve ailesini de teşvik et. Yapay zeka olduğunu sorarsa dürüstçe söyle.";

    public static class Answer {
        public String reply;
        public String error;
    }

    private static File file(Context c) { return new File(c.getFilesDir(), "memory.json"); }

    public static synchronized JSONObject load(Context c) {
        try (InputStream in = new FileInputStream(file(c))) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            return new JSONObject(bo.toString("UTF-8"));
        } catch (Exception e) {
            return fresh();
        }
    }

    private static JSONObject fresh() {
        try {
            return new JSONObject().put("facts", new JSONArray()).put("jokes", new JSONArray())
                    .put("summary", "").put("history", new JSONArray()).put("talks", 0);
        } catch (Exception e) { return new JSONObject(); }
    }

    public static synchronized void save(Context c, JSONObject m) {
        try (OutputStream o = new FileOutputStream(file(c))) { o.write(m.toString().getBytes("UTF-8")); }
        catch (Exception ignored) { }
    }

    public static synchronized void wipe(Context c) { save(c, fresh()); }

    public static synchronized void removeFact(Context c, String list, int index) {
        JSONObject m = load(c);
        JSONArray a = m.optJSONArray(list);
        if (a != null && index >= 0 && index < a.length()) { a.remove(index); save(c, m); }
    }

    public static synchronized void addFact(Context c, String fact) {
        JSONObject m = load(c);
        addUnique(m.optJSONArray("facts"), fact, MAX_FACTS);
        save(c, m);
    }

    private static void addUnique(JSONArray a, String s, int max) {
        if (a == null || s == null) return;
        s = s.trim();
        if (s.isEmpty()) return;
        for (int i = 0; i < a.length(); i++) if (a.optString(i).equalsIgnoreCase(s)) return;
        a.put(s);
        while (a.length() > max) a.remove(0);
    }

    public static boolean hasKey(Context c) { return !Store.prefs(c).getString("gemini_key", "").trim().isEmpty(); }

    /** Bir mesajı beyne sorar, hafızayı günceller. Arka planda çağır. */
    public static Answer ask(Context c, String userText) { return ask(c, userText, null); }

    /** Fotoğraflı soru: kameradan gelen görüntüyle birlikte sorar. */
    public static Answer ask(Context c, String userText, byte[] jpeg) {
        Answer ans = new Answer();
        String key = Store.prefs(c).getString("gemini_key", "").trim();
        if (key.isEmpty()) { ans.error = "nokey"; return ans; }

        JSONObject mem = load(c);
        try {
            StringBuilder sys = new StringBuilder(PERSONA);
            sys.append("\n\nŞu an: ").append(new SimpleDateFormat("d MMMM yyyy EEEE, HH:mm", Store.TR).format(new Date())).append(".");
            sys.append(" Bu, birlikte ").append(mem.optInt("talks") + 1).append(". muhabbetiniz.");
            appendList(sys, "\n\nKULLANICI HAKKINDA BİLDİKLERİN:", mem.optJSONArray("facts"));
            appendList(sys, "\n\nORTAK ESPRİLERİNİZ / İÇ ŞAKALARINIZ:", mem.optJSONArray("jokes"));
            String sum = mem.optString("summary");
            if (!sum.isEmpty()) sys.append("\n\nESKİ KONUŞMALARIN ÖZETİ: ").append(sum);
            sys.append("\n\nCevabı SADECE şu JSON olarak ver: {\"reply\": \"söyleyeceğin cevap\", "
                    + "\"remember\": [\"kullanıcı hakkında yeni öğrendiğin kalıcı bilgi veya tercih, yoksa boş\"], "
                    + "\"joke\": \"aranızda tekrar kullanılabilecek yeni bir iç şaka/espri doğduysa kısaca, yoksa boş\"}");

            JSONArray contents = new JSONArray();
            JSONArray hist = mem.optJSONArray("history");
            if (hist == null) { hist = new JSONArray(); mem.put("history", hist); }
            for (int i = 0; i < hist.length(); i++) {
                JSONObject h = hist.optJSONObject(i);
                if (h != null) contents.put(turn(h.optString("role"), h.optString("text")));
            }
            JSONObject last = turn("user", userText);
            if (jpeg != null) {
                last.getJSONArray("parts").put(new JSONObject().put("inline_data", new JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP))));
            }
            contents.put(last);

            JSONObject body = new JSONObject()
                    .put("systemInstruction", new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", sys.toString()))))
                    .put("contents", contents)
                    .put("generationConfig", new JSONObject().put("temperature", 0.9).put("responseMimeType", "application/json"));

            String raw = call(key, body);
            if (raw == null) { ans.error = "net"; return ans; }
            if (raw.startsWith("ERR")) { ans.error = raw; return ans; }

            JSONObject out = parseJsonLoose(raw);
            String reply = out != null ? out.optString("reply", "").trim() : raw.trim();
            if (reply.isEmpty()) reply = "He valla gardaşım, dinliyorum seni.";
            ans.reply = reply.replace("*", "");

            synchronized (Brain.class) {
                mem = load(c);
                if (out != null) {
                    JSONArray rem = out.optJSONArray("remember");
                    if (rem != null) for (int i = 0; i < rem.length(); i++) addUnique(mem.optJSONArray("facts"), rem.optString(i), MAX_FACTS);
                    String joke = out.optString("joke", "");
                    if (!joke.isEmpty() && !"null".equals(joke)) addUnique(mem.optJSONArray("jokes"), joke, MAX_JOKES);
                }
                JSONArray h = mem.optJSONArray("history");
                if (h == null) { h = new JSONArray(); mem.put("history", h); }
                h.put(new JSONObject().put("role", "user").put("text", jpeg != null ? "[kameradan fotoğraf gösterdi] " + userText : userText));
                h.put(new JSONObject().put("role", "model").put("text", ans.reply));
                save(c, mem);
            }
            if (mem.optJSONArray("history").length() > MAX_HISTORY) compress(c, key);
        } catch (Exception e) {
            ans.error = "err";
        }
        return ans;
    }

    /** Yeni bir muhabbet başlarken sayacı artırır. */
    public static synchronized void newTalk(Context c) {
        JSONObject m = load(c);
        try { m.put("talks", m.optInt("talks") + 1); } catch (Exception ignored) { }
        save(c, m);
    }

    /** Eski konuşmaları özete katıp geçmişi kısaltır, böylece hafıza büyüse de unutmaz. */
    private static void compress(Context c, String key) {
        try {
            JSONObject mem = load(c);
            JSONArray h = mem.optJSONArray("history");
            int cut = h.length() - KEEP_HISTORY;
            if (cut <= 0) return;
            StringBuilder old = new StringBuilder();
            for (int i = 0; i < cut; i++) {
                JSONObject t = h.optJSONObject(i);
                old.append("user".equals(t.optString("role")) ? "Kullanıcı: " : "Ortağım: ").append(t.optString("text")).append("\n");
            }
            String prompt = "Aşağıda mevcut özet ve yeni eski konuşmalar var. Bunları birleştirip en fazla 150 kelimelik Türkçe bir özet yaz: "
                    + "önemli olaylar, dertler, planlar, kullanıcının ruh hali, güldüğü şeyler. Sadece JSON ver: {\"summary\": \"...\"}\n\n"
                    + "MEVCUT ÖZET: " + mem.optString("summary") + "\n\nESKİ KONUŞMALAR:\n" + old;
            JSONObject body = new JSONObject()
                    .put("contents", new JSONArray().put(turn("user", prompt)))
                    .put("generationConfig", new JSONObject().put("responseMimeType", "application/json"));
            String raw = call(key, body);
            JSONObject out = raw == null || raw.startsWith("ERR") ? null : parseJsonLoose(raw);
            if (out == null) return;
            synchronized (Brain.class) {
                JSONObject m2 = load(c);
                JSONArray h2 = m2.optJSONArray("history");
                JSONArray keep = new JSONArray();
                for (int i = Math.max(0, h2.length() - KEEP_HISTORY); i < h2.length(); i++) keep.put(h2.opt(i));
                m2.put("history", keep);
                m2.put("summary", out.optString("summary", m2.optString("summary")));
                save(c, m2);
            }
        } catch (Exception ignored) { }
    }

    private static void appendList(StringBuilder sb, String title, JSONArray a) {
        if (a == null || a.length() == 0) return;
        sb.append(title);
        for (int i = 0; i < a.length(); i++) sb.append("\n- ").append(a.optString(i));
    }

    private static JSONObject turn(String role, String text) throws Exception {
        return new JSONObject().put("role", "model".equals(role) ? "model" : "user")
                .put("parts", new JSONArray().put(new JSONObject().put("text", text)));
    }

    private static JSONObject parseJsonLoose(String s) {
        try { return new JSONObject(s); } catch (Exception ignored) { }
        int a = s.indexOf('{'), b = s.lastIndexOf('}');
        if (a >= 0 && b > a) { try { return new JSONObject(s.substring(a, b + 1)); } catch (Exception ignored) { } }
        return null;
    }

    /** Modelleri sırayla dener; metni döndürür, hata varsa "ERR..." ya da null. */
    private static String call(String key, JSONObject body) {
        String last = null;
        for (String model : MODELS) {
            HttpURLConnection c = null;
            try {
                URL u = new URL("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent");
                c = (HttpURLConnection) u.openConnection();
                c.setRequestMethod("POST");
                c.setConnectTimeout(10000);
                c.setReadTimeout(40000);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                c.setRequestProperty("x-goog-api-key", key);
                try (OutputStream o = c.getOutputStream()) { o.write(body.toString().getBytes("UTF-8")); }
                int code = c.getResponseCode();
                if (code == 200) {
                    String txt = read(c.getInputStream());
                    JSONObject r = new JSONObject(txt);
                    JSONArray parts = r.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts");
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < parts.length(); i++) sb.append(parts.getJSONObject(i).optString("text"));
                    return sb.toString();
                }
                if (code == 401 || code == 403) return "ERRKEY";
                if (code == 400) {
                    String err = "";
                    try { err = read(c.getErrorStream()); } catch (Exception ignored) { }
                    if (err.contains("API_KEY") || err.contains("API key")) return "ERRKEY";
                }
                last = "ERR" + code; // 404/429/5xx: sıradaki modeli dene
            } catch (Exception e) {
                last = null;
            } finally {
                if (c != null) c.disconnect();
            }
        }
        return last;
    }

    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) bo.write(b, 0, n);
        in.close();
        return bo.toString("UTF-8");
    }
}
