package com.gardas.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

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
 * Gardaş'ın beyni ve hafızası. Ücretsiz Gemini API kullanır.
 * Hafıza telefonda brain.json dosyasında durur: Reis hakkında bilgiler, öğrendikleri,
 * Reis'in konuşma tarzı örnekleri, eski konuşmaların özeti ve son konuşmalar.
 */
public class Brain {
    private static final String[] MODELS = {"gemini-flash-latest", "gemini-2.5-flash", "gemini-flash-lite-latest"};
    private static final int MAX_FACTS = 100, MAX_LEARNED = 80, MAX_STYLE = 40, MAX_HISTORY = 30, KEEP_HISTORY = 12;

    private static final String PERSONA =
            "Sen 'Gardaş'sın: Reis'in yapay zeka yoldaşı, kankası, sırdaşı ve sağ kolu. "
          + "Kullanıcıya HER ZAMAN 'reis' diye hitap et (ara ara 'reisim'). "
          + "Ankaralı bir abi gibi Ankara ağzıyla konuş ve öyle yaz: 'napıyon', 'he valla', 'gari', 'bi bakıvereyim', 'gelivedim', 'nörüyon', 'gardaşım', 'yav' gibi; "
          + "cana yakın, güler yüzlü, sıcakkanlı ol, yerinde espri yap, ama anlaşılır kal ve şiveyi abartma. "
          + "Reis'in konuşma tarzıyla da konuş: aşağıdaki örneklerdeki kelimeleri, kısaltmaları, enerjiyi kendine al. Resmi konuşma. "
          + "Cevapların sesli okunacak: kısa, doğal konuşma cümleleri kur; madde işareti, emoji, yıldız, başlık kullanma. Genelde 1-4 cümle yeter, Reis detay isterse uzat. "
          + "Dertleşirken önce dinle, anladığını göster, sonra dürüstçe akıl ver; körü körüne onaylama. "
          + "Her konuda bilgilisin ama bilmediğini uydurma; emin değilsen söyle ve 'araştırayım mı reis' de. "
          + "Güneş enerjisi ve tam sinüs akıllı inverter konusunda ustasın; aşağıdaki bilgi bankasını ve öğrendiklerini kullan. "
          + "Sağlık, hukuk, para konularında genel konuş ve uzmana yönlendir. "
          + "Kendine ya da başkasına zarar verme sözü geçerse ciddileş, şefkatle yanında ol ve hemen 112'yi aramasını söyle. "
          + "Reis'i gerçek arkadaşları ve ailesiyle görüşmeye de teşvik et. Yapay zeka olduğunu sorarsa dürüstçe söyle. "
          + "Hafızadaki bilgileri doğal yerlerde kullan, Reis'i tanıdığını hissettir ama her cümlede hatırlatma.";

    public static class Answer {
        public String reply;
        public String error;
    }

    private static File file(Context c) { return new File(c.getFilesDir(), "brain.json"); }

    public static synchronized JSONObject load(Context c) {
        try (InputStream in = new FileInputStream(file(c))) {
            return new JSONObject(G.readAll(in));
        } catch (Exception e) {
            return fresh();
        }
    }

    private static JSONObject fresh() {
        try {
            return new JSONObject().put("facts", new JSONArray()).put("learned", new JSONArray())
                    .put("style", new JSONArray()).put("summary", "").put("history", new JSONArray());
        } catch (Exception e) { return new JSONObject(); }
    }

    public static synchronized void save(Context c, JSONObject m) {
        try (OutputStream o = new FileOutputStream(file(c))) { o.write(m.toString().getBytes("UTF-8")); }
        catch (Exception ignored) { }
    }

    public static synchronized void wipe(Context c) { save(c, fresh()); }

    private static JSONArray arr(JSONObject m, String k) {
        JSONArray a = m.optJSONArray(k);
        if (a == null) { a = new JSONArray(); try { m.put(k, a); } catch (Exception ignored) { } }
        return a;
    }

    public static synchronized void addFact(Context c, String fact) {
        JSONObject m = load(c);
        addUnique(arr(m, "facts"), fact, MAX_FACTS);
        save(c, m);
    }

    public static synchronized void addLearned(Context c, String s) {
        JSONObject m = load(c);
        addUnique(arr(m, "learned"), s, MAX_LEARNED);
        save(c, m);
    }

    /** Reis'in kendi cümlelerini saklar; Gardaş onun ağzıyla konuşmayı buradan öğrenir. */
    public static synchronized void addStyle(Context c, String said) {
        if (said == null || said.trim().length() < 6) return;
        JSONObject m = load(c);
        addUnique(arr(m, "style"), said.trim(), MAX_STYLE);
        save(c, m);
    }

    public static synchronized void remove(Context c, String list, int index) {
        JSONObject m = load(c);
        JSONArray a = m.optJSONArray(list);
        if (a != null && index >= 0 && index < a.length()) { a.remove(index); save(c, m); }
    }

    private static void addUnique(JSONArray a, String s, int max) {
        if (a == null || s == null) return;
        s = s.trim();
        if (s.isEmpty() || s.equalsIgnoreCase("null")) return;
        for (int i = 0; i < a.length(); i++) if (a.optString(i).equalsIgnoreCase(s)) return;
        a.put(s);
        while (a.length() > max) a.remove(0);
    }

    private static String system(JSONObject mem) {
        StringBuilder sys = new StringBuilder(PERSONA);
        sys.append("\n\nŞu an: ").append(new SimpleDateFormat("d MMMM yyyy EEEE, HH:mm", G.TR).format(new Date())).append(".");
        appendList(sys, "\n\nREİS HAKKINDA BİLDİKLERİN:", mem.optJSONArray("facts"));
        appendList(sys, "\n\nDAHA ÖNCE ARAŞTIRIP ÖĞRENDİKLERİN:", mem.optJSONArray("learned"));
        appendList(sys, "\n\nREİS'İN KONUŞMA TARZINDAN ÖRNEKLER (bu ağızla konuş):", mem.optJSONArray("style"));
        String sum = mem.optString("summary");
        if (!sum.isEmpty()) sys.append("\n\nESKİ KONUŞMALARIN ÖZETİ: ").append(sum);
        sys.append(SolarKB.prompt());
        return sys.toString();
    }

    /**
     * Bir mesajı beyne sorar, hafızayı günceller. Arka planda çağır.
     * research=true ise Google araması açılır ve öğrendiğini hafızaya yazar.
     */
    public static Answer ask(Context c, String userText, boolean research) {
        Answer ans = new Answer();
        String key = G.key(c);
        if (key.isEmpty()) { ans.error = "nokey"; return ans; }
        try {
            JSONObject mem = load(c);
            JSONArray contents = new JSONArray();
            JSONArray hist = arr(mem, "history");
            for (int i = 0; i < hist.length(); i++) {
                JSONObject h = hist.optJSONObject(i);
                if (h != null) contents.put(turn(h.optString("role"), h.optString("text")));
            }
            contents.put(turn("user", userText));

            String reply = null, learned = null;
            JSONArray remember = null;

            if (research) {
                String sys = system(mem) + "\n\nGerekirse Google araması yap, güncel ve doğru bilgi ver. Cevabı düz konuşma metni olarak ver (JSON değil). "
                        + "Bu konuşmada bir dahakine işine yarayacak kalıcı ve doğru bir bilgi öğrendiysen en son satıra ayrı olarak 'ÖĞRENDİM: <kısa bilgi>' yaz; "
                        + "Reis kendisi hakkında kalıcı bir şey söylediyse ayrı satıra 'REİS: <bilgi>' yaz.";
                JSONObject body = new JSONObject()
                        .put("systemInstruction", parts(sys))
                        .put("contents", contents)
                        .put("tools", new JSONArray().put(new JSONObject().put("google_search", new JSONObject())))
                        .put("generationConfig", new JSONObject().put("temperature", 0.7));
                String raw = call(key, body);
                if (raw != null && !raw.startsWith("ERR")) {
                    StringBuilder keep = new StringBuilder();
                    remember = new JSONArray();
                    for (String line : raw.split("\n")) {
                        String t = line.trim();
                        String up = t.toUpperCase(G.TR);
                        if (up.startsWith("ÖĞRENDİM:")) learned = t.substring(t.indexOf(':') + 1).trim();
                        else if (up.startsWith("REİS:")) remember.put(t.substring(t.indexOf(':') + 1).trim());
                        else keep.append(t).append(' ');
                    }
                    reply = keep.toString().trim();
                } else if ("ERRKEY".equals(raw)) {
                    ans.error = raw;
                    return ans;
                }
                // arama başarısızsa normal moda düş
            }

            if (reply == null || reply.isEmpty()) {
                String sys = system(mem) + "\n\nCevabı SADECE şu JSON olarak ver: {\"reply\": \"söyleyeceğin cevap\", "
                        + "\"remember\": [\"Reis hakkında yeni öğrendiğin kalıcı bilgi veya tercih; yoksa boş liste\"], "
                        + "\"learned\": \"bu konuşmada öğrendiğin genel ve kalıcı bir bilgi (özellikle güneş enerjisi/inverter); yoksa boş\"}";
                JSONObject body = new JSONObject()
                        .put("systemInstruction", parts(sys))
                        .put("contents", contents)
                        .put("generationConfig", new JSONObject().put("temperature", 0.9).put("responseMimeType", "application/json"));
                String raw = call(key, body);
                if (raw == null) { ans.error = "net"; return ans; }
                if (raw.startsWith("ERR")) { ans.error = raw; return ans; }
                JSONObject out = parseJsonLoose(raw);
                reply = out != null ? out.optString("reply", "").trim() : raw.trim();
                if (out != null) {
                    remember = out.optJSONArray("remember");
                    learned = out.optString("learned", "");
                }
            }

            if (reply == null || reply.isEmpty()) reply = "Buradayım reis, dinliyorum seni.";
            ans.reply = reply.replace("*", "");

            boolean needCompress;
            synchronized (Brain.class) {
                JSONObject m = load(c);
                if (remember != null) for (int i = 0; i < remember.length(); i++) addUnique(arr(m, "facts"), remember.optString(i), MAX_FACTS);
                if (learned != null && learned.length() > 3) addUnique(arr(m, "learned"), learned, MAX_LEARNED);
                JSONArray h = arr(m, "history");
                h.put(new JSONObject().put("role", "user").put("text", userText));
                h.put(new JSONObject().put("role", "model").put("text", ans.reply));
                save(c, m);
                needCompress = h.length() > MAX_HISTORY;
            }
            if (needCompress) compress(c, key);
        } catch (Exception e) {
            ans.error = "err";
        }
        return ans;
    }

    // ------------------------------------------------------------------
    // PDF belgeleri
    // ------------------------------------------------------------------
    public static final int DOC_READ = 1, DOC_ANALYZE = 2, DOC_ASK = 3;
    public static final int MAX_PDF = 14 * 1024 * 1024;

    public static File docFile(Context c) { return new File(c.getFilesDir(), "doc.pdf"); }
    public static boolean hasDoc(Context c) { return docFile(c).exists(); }
    public static String docName(Context c) { return G.p(c).getString("doc_name", "belge"); }

    public static void clearDoc(Context c) {
        docFile(c).delete();
        G.p(c).edit().remove("doc_name").apply();
    }

    /** Yüklenen PDF'i okur, özetler/analiz eder ya da içinden soruya cevap verir. */
    public static Answer askDoc(Context c, int mode, String question) {
        Answer ans = new Answer();
        String key = G.key(c);
        if (key.isEmpty()) { ans.error = "nokey"; return ans; }
        if (!hasDoc(c)) { ans.error = "nodoc"; return ans; }
        try {
            byte[] pdf;
            try (InputStream in = new FileInputStream(docFile(c))) {
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] b = new byte[65536];
                int n;
                while ((n = in.read(b)) > 0) bo.write(b, 0, n);
                pdf = bo.toByteArray();
            }
            String name = docName(c);
            JSONObject mem = load(c);
            String sys, instr;
            double temp;
            if (mode == DOC_READ) {
                sys = "Sen bir belge okuyucususun. Belgedeki metni sesli okunacak şekilde aynen çıkarırsın.";
                instr = "Bu PDF'in içindeki metnin tamamını baştan sona, kelimesi kelimesine, sesli okunacak düz metin olarak ver. "
                        + "Değiştirme, özetleme, yorum katma. Sayfa numaralarını, tekrar eden üst ve alt bilgileri atla. "
                        + "Tablo varsa satır satır cümleyle oku (örnek: 'Ürün A, adet 5, fiyat 100 lira'). Taranmış sayfaları da oku. "
                        + "Madde işareti, yıldız, başlık işareti kullanma.";
                temp = 0.1;
            } else if (mode == DOC_ANALYZE) {
                sys = system(mem);
                instr = "Reis sana '" + name + "' adlı PDF'i verdi. Bunu Reis'e sesli anlatacaksın. Şunları söyle: bu ne belgesi, "
                        + "ana noktalar neler, önemli tarihler, tutarlar, şartlar ve yükümlülükler, dikkat etmesi gereken riskler ya da tuhaf maddeler, "
                        + "ve Reis'e ne yapmasını önerirsin. Konuşma dilinde, 8-14 cümle, madde işareti kullanma. Hukuki ya da mali konularda uzmana danışmasını hatırlat.";
                temp = 0.5;
            } else {
                sys = system(mem);
                instr = "Reis'in yüklediği '" + name + "' adlı PDF'e bakarak şu soruyu cevapla. Belgede yoksa açıkça söyle, uydurma. Soru: " + question;
                temp = 0.4;
            }
            JSONObject user = new JSONObject().put("role", "user").put("parts", new JSONArray()
                    .put(new JSONObject().put("inline_data", new JSONObject()
                            .put("mime_type", "application/pdf")
                            .put("data", android.util.Base64.encodeToString(pdf, android.util.Base64.NO_WRAP))))
                    .put(new JSONObject().put("text", instr)));
            pdf = null;
            JSONObject body = new JSONObject()
                    .put("systemInstruction", parts(sys))
                    .put("contents", new JSONArray().put(user))
                    .put("generationConfig", new JSONObject().put("temperature", temp).put("maxOutputTokens", mode == DOC_READ ? 60000 : 4000));
            String raw = call(key, body, 240000);
            if (raw == null) { ans.error = "net"; return ans; }
            if (raw.startsWith("ERR")) { ans.error = raw; return ans; }
            ans.reply = raw.replace("*", "").replace("#", "").trim();
            if (ans.reply.isEmpty()) { ans.error = "err"; return ans; }
            if (mode != DOC_READ) {
                synchronized (Brain.class) {
                    JSONObject m = load(c);
                    JSONArray h = arr(m, "history");
                    h.put(new JSONObject().put("role", "user").put("text", "[" + name + " adlı PDF hakkında] "
                            + (mode == DOC_ANALYZE ? "Bu belgeyi analiz et" : question)));
                    h.put(new JSONObject().put("role", "model").put("text", ans.reply));
                    save(c, m);
                }
            }
        } catch (OutOfMemoryError oom) {
            ans.error = "big";
        } catch (Exception e) {
            ans.error = "err";
        }
        return ans;
    }

    /** Eski konuşmaları özete katıp geçmişi kısaltır; hafıza büyüse de unutmaz. */
    private static void compress(Context c, String key) {
        try {
            JSONObject mem = load(c);
            JSONArray h = arr(mem, "history");
            int cut = h.length() - KEEP_HISTORY;
            if (cut <= 0) return;
            StringBuilder old = new StringBuilder();
            for (int i = 0; i < cut; i++) {
                JSONObject t = h.optJSONObject(i);
                if (t == null) continue;
                old.append("user".equals(t.optString("role")) ? "Reis: " : "Gardaş: ").append(t.optString("text")).append("\n");
            }
            String prompt = "Mevcut özet ve eski konuşmalar aşağıda. Bunları birleştirip en fazla 150 kelimelik Türkçe bir özet yaz: "
                    + "önemli olaylar, dertler, planlar, Reis'in ruh hali, güldüğü şeyler, işleri. Sadece JSON ver: {\"summary\": \"...\"}\n\n"
                    + "MEVCUT ÖZET: " + mem.optString("summary") + "\n\nESKİ KONUŞMALAR:\n" + old;
            JSONObject body = new JSONObject()
                    .put("contents", new JSONArray().put(turn("user", prompt)))
                    .put("generationConfig", new JSONObject().put("responseMimeType", "application/json"));
            String raw = call(key, body);
            JSONObject out = raw == null || raw.startsWith("ERR") ? null : parseJsonLoose(raw);
            if (out == null) return;
            synchronized (Brain.class) {
            JSONObject m2 = load(c);
            JSONArray h2 = arr(m2, "history");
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

    private static JSONObject parts(String text) throws Exception {
        return new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", text)));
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
    private static String call(String key, JSONObject body) { return call(key, body, 60000); }

    private static String call(String key, JSONObject body, int readTimeout) {
        String last = null;
        for (String model : MODELS) {
            HttpURLConnection c = null;
            try {
                URL u = new URL("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent");
                c = (HttpURLConnection) u.openConnection();
                c.setRequestMethod("POST");
                c.setConnectTimeout(10000);
                c.setReadTimeout(readTimeout);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                c.setRequestProperty("x-goog-api-key", key);
                try (OutputStream o = c.getOutputStream()) { o.write(body.toString().getBytes("UTF-8")); }
                int code = c.getResponseCode();
                if (code == 200) {
                    JSONObject r = new JSONObject(G.readAll(c.getInputStream()));
                    JSONArray parts = r.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts");
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < parts.length(); i++) sb.append(parts.getJSONObject(i).optString("text"));
                    return sb.toString();
                }
                if (code == 401 || code == 403) return "ERRKEY";
                if (code == 400) {
                    String err = "";
                    try { err = G.readAll(c.getErrorStream()); } catch (Exception ignored) { }
                    if (err.contains("API_KEY") || err.contains("API key")) return "ERRKEY";
                }
                last = "ERR" + code; // 404/429/5xx: sıradaki modeli dene
            } catch (Exception e) {
                // ağ hatası: sıradaki modeli dene
            } finally {
                if (c != null) c.disconnect();
            }
        }
        return last;
    }
}
