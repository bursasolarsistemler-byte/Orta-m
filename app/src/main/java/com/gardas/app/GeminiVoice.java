package com.gardas.app;

import android.content.Context;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ücretsiz Gemini anahtarıyla Ankara ağzı, sıcak ve samimi ses üretir.
 * Kota dolarsa bir süre telefon sesine bırakır, sonra yine dener.
 */
public final class GeminiVoice {
    private GeminiVoice() { }

    private static final String[] MODELS = {"gemini-3.1-flash-tts-preview", "gemini-2.5-flash-preview-tts"};

    /** Ayarlarda seçilebilen erkek sesler: ad, açıklama. */
    public static final String[][] VOICES = {
            {"Achird", "Samimi, cana yakın (önerilen)"},
            {"Umbriel", "Rahat, sakin abi"},
            {"Algieba", "Yumuşak, sıcak"},
            {"Charon", "Tok, güven veren"},
            {"Puck", "Neşeli, enerjik"},
            {"Orus", "Kararlı, net"},
            {"Fenrir", "Heyecanlı, coşkulu"},
    };

    public static final String DEFAULT_STYLE =
            "Ankara şivesiyle, 30-35 yaşlarında, sıcakkanlı, güler yüzlü, samimi bir abi gibi; rahat ve doğal tempoda, gülümseyerek";

    private static volatile long blockedUntil = 0;

    public static class Audio {
        public byte[] pcm;
        public int rate = 24000;
    }

    public static boolean available() { return System.currentTimeMillis() > blockedUntil; }

    public static String voice(Context c) { return G.p(c).getString("gemini_voice_name", "Achird"); }

    public static String style(Context c) {
        String s = G.p(c).getString("voice_style", "").trim();
        return s.isEmpty() ? DEFAULT_STYLE : s;
    }

    public static Audio fetch(Context c, String text) {
        String key = G.key(c);
        if (key.isEmpty() || !available()) return null;
        try {
            String prompt = "Aşağıdaki Türkçe metni " + style(c) + " seslendir. Sadece tırnak içindeki metni söyle:\n\"" + text + "\"";
            JSONObject body = new JSONObject()
                    .put("contents", new JSONArray().put(new JSONObject()
                            .put("parts", new JSONArray().put(new JSONObject().put("text", prompt)))))
                    .put("generationConfig", new JSONObject()
                            .put("responseModalities", new JSONArray().put("AUDIO"))
                            .put("speechConfig", new JSONObject().put("voiceConfig", new JSONObject()
                                    .put("prebuiltVoiceConfig", new JSONObject().put("voiceName", voice(c))))));
            for (String model : MODELS) {
                HttpURLConnection h = null;
                try {
                    URL u = new URL("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent");
                    h = (HttpURLConnection) u.openConnection();
                    h.setRequestMethod("POST");
                    h.setConnectTimeout(8000);
                    h.setReadTimeout(30000);
                    h.setDoOutput(true);
                    h.setRequestProperty("Content-Type", "application/json");
                    h.setRequestProperty("x-goog-api-key", key);
                    try (OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes("UTF-8")); }
                    int code = h.getResponseCode();
                    if (code == 200) {
                        JSONObject r = new JSONObject(G.readAll(h.getInputStream()));
                        JSONArray parts = r.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts");
                        for (int i = 0; i < parts.length(); i++) {
                            JSONObject p = parts.getJSONObject(i);
                            JSONObject inl = p.optJSONObject("inlineData");
                            if (inl == null) inl = p.optJSONObject("inline_data");
                            if (inl == null) continue;
                            Audio a = new Audio();
                            a.pcm = Base64.decode(inl.optString("data"), Base64.DEFAULT);
                            String mime = inl.optString("mimeType", inl.optString("mime_type", ""));
                            Matcher m = Pattern.compile("rate=(\\d+)").matcher(mime);
                            if (m.find()) a.rate = Integer.parseInt(m.group(1));
                            if (a.pcm.length > 0) return a;
                        }
                        return null;
                    }
                    if (code == 429) { blockedUntil = System.currentTimeMillis() + 15 * 60 * 1000L; return null; }
                    if (code == 401 || code == 403) { blockedUntil = System.currentTimeMillis() + 30 * 60 * 1000L; return null; }
                    // 404/400/5xx: sıradaki modeli dene
                } catch (Exception e) {
                    // ağ hatası: sıradaki model
                } finally {
                    if (h != null) h.disconnect();
                }
            }
            blockedUntil = System.currentTimeMillis() + 5 * 60 * 1000L;
        } catch (Exception ignored) { }
        return null;
    }
}
