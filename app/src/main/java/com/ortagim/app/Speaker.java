package com.ortagim.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Konuşma motoru. Ayarlarda ElevenLabs anahtarı varsa Ortağım'ın kendi sesiyle
 * (Mustafa) konuşur, yoksa telefonun Türkçe sesini kullanır. Cümleleri sırayla okur.
 */
public class Speaker implements TextToSpeech.OnInitListener {
    private static Speaker inst;

    public static synchronized Speaker get(Context c) {
        if (inst == null) inst = new Speaker(c.getApplicationContext());
        return inst;
    }

    private static class Item {
        String text;
        Runnable done;
        Item(String t, Runnable d) { text = t; done = d; }
    }

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final ArrayDeque<Item> queue = new ArrayDeque<>();
    private TextToSpeech tts;
    private int ttsState = 0; // 0 bekliyor, 1 hazır, -1 yok
    private boolean busy = false;
    private Item current;
    private MediaPlayer player;
    private int seq = 0;

    public interface Listener { void onSpeaking(boolean on); }
    private final java.util.List<Listener> listeners = new java.util.concurrent.CopyOnWriteArrayList<>();
    public void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    public void removeListener(Listener l) { listeners.remove(l); }
    public boolean isSpeaking() { return busy || !queue.isEmpty(); }
    private void notifySpeaking(boolean on) { for (Listener l : listeners) { try { l.onSpeaking(on); } catch (Exception ignored) { } } }

    private Speaker(Context c) {
        ctx = c;
        tts = new TextToSpeech(c, this);
    }

    @Override
    public void onInit(int status) {
        main.post(() -> {
            if (status == TextToSpeech.SUCCESS) {
                tts.setLanguage(Store.TR);
                tts.setAudioAttributes(attrs());
                ttsState = 1;
                applyVoice();
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) { }
                    @Override public void onDone(String id) { main.post(() -> finish(id)); }
                    @Override public void onError(String id) { main.post(() -> finish(id)); }
                });
                ttsState = 1;
            } else {
                ttsState = -1;
            }
            next();
        });
    }

    /** Ayarlardaki ücretsiz telefon sesini, inceliği ve hızı uygular. */
    public void applyVoice() {
        if (ttsState != 1) return;
        SharedPreferences p = Store.prefs(ctx);
        String vn = p.getString("tts_voice", "");
        try {
            if (!vn.isEmpty() && tts.getVoices() != null)
                for (Voice v : tts.getVoices()) if (v.getName().equals(vn)) { tts.setVoice(v); break; }
        } catch (Exception ignored) { }
        tts.setPitch(p.getFloat("pitch", 0.9f));
        tts.setSpeechRate(p.getFloat("rate", 1.0f));
    }

    /** Telefonda yüklü Türkçe seslerin adları. */
    public List<String> turkishVoices() {
        List<String> out = new ArrayList<>();
        try {
            if (ttsState == 1 && tts.getVoices() != null)
                for (Voice v : tts.getVoices())
                    if ("tr".equals(v.getLocale().getLanguage())) out.add(v.getName());
        } catch (Exception ignored) { }
        Collections.sort(out);
        return out;
    }

    private static AudioAttributes attrs() {
        return new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build();
    }

    public void say(String text) { say(text, null); }

    public void say(String text, Runnable done) {
        main.post(() -> {
            queue.add(new Item(text, done));
            next();
        });
    }

    public void stop() {
        main.post(() -> {
            queue.clear();
            seq++;
            if (tts != null && ttsState == 1) tts.stop();
            if (player != null) { try { player.stop(); player.release(); } catch (Exception ignored) { } player = null; }
            if (track != null) { try { track.stop(); track.release(); } catch (Exception ignored) { } track = null; }
            current = null;
            busy = false;
            notifySpeaking(false);
        });
    }

    /** Sıcak ses açık mı ve bugün kota bitmemiş mi? */
    private boolean warmOn() {
        android.content.SharedPreferences p = Store.prefs(ctx);
        if (!p.getBoolean("warm_voice", true)) return false;
        if (p.getString("gemini_key", "").trim().isEmpty()) return false;
        String today = new java.text.SimpleDateFormat("yyyyMMdd", Store.TR).format(new java.util.Date());
        return !today.equals(p.getString("warm_exhausted", ""));
    }

    private void next() {
        if (busy || queue.isEmpty()) return;
        boolean warm = warmOn();
        if (!warm && ttsState == 0) return; // telefon sesi hazır olunca devam
        busy = true;
        notifySpeaking(true);
        current = queue.poll();
        final int mySeq = ++seq;
        final Item it = current;
        if (warm) {
            final String key = Store.prefs(ctx).getString("gemini_key", "").trim();
            final String voice = Store.prefs(ctx).getString("warm_name", "Achird");
            net.execute(() -> {
                Object[] pcm = warmPcm(it.text, key, voice);
                main.post(() -> {
                    if (mySeq != seq) return;
                    if (pcm != null) playPcm((byte[]) pcm[0], (Integer) pcm[1], mySeq); else phone(it.text, mySeq);
                });
            });
        } else {
            phone(it.text, mySeq);
        }
    }

    private android.media.AudioTrack track;

    private void playPcm(byte[] data, int rate, int mySeq) {
        try {
            int len = data.length & ~1;
            track = new android.media.AudioTrack.Builder()
                    .setAudioAttributes(attrs())
                    .setAudioFormat(new android.media.AudioFormat.Builder()
                            .setSampleRate(rate)
                            .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(android.media.AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(len)
                    .build();
            track.write(data, 0, len);
            track.play();
            long ms = (long) (len / 2) * 1000L / rate + 250;
            final android.media.AudioTrack my = track;
            main.postDelayed(() -> {
                try { my.stop(); my.release(); } catch (Exception ignored) { }
                if (track == my) track = null;
                finish(String.valueOf(mySeq));
            }, ms);
        } catch (Exception e) {
            if (current != null) phone(current.text, mySeq); else finish(String.valueOf(mySeq));
        }
    }

    private static final String[] TTS_MODELS = {"gemini-3.8-flash-tts", "gemini-3.1-flash-tts-preview", "gemini-2.5-flash-preview-tts"};
    private static final String STYLE = "Şunu 30'lu yaşlarda, sıcakkanlı, samimi, güler yüzlü Ankaralı bir erkek arkadaş gibi, "
            + "rahat ve içten bir tonla, doğal bir hızda Türkçe söyle: ";

    /** Gemini ses modelinden ham ses (PCM) ister. {veri, örnekleme hızı} ya da null döner. */
    private Object[] warmPcm(String text, String key, String voice) {
        boolean quota = false;
        for (String model : TTS_MODELS) {
            HttpURLConnection c = null;
            try {
                URL u = new URL("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent");
                c = (HttpURLConnection) u.openConnection();
                c.setRequestMethod("POST");
                c.setConnectTimeout(8000);
                c.setReadTimeout(30000);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                c.setRequestProperty("x-goog-api-key", key);
                JSONObject body = new JSONObject()
                        .put("contents", new org.json.JSONArray().put(new JSONObject().put("parts",
                                new org.json.JSONArray().put(new JSONObject().put("text", STYLE + text)))))
                        .put("generationConfig", new JSONObject()
                                .put("responseModalities", new org.json.JSONArray().put("AUDIO"))
                                .put("speechConfig", new JSONObject().put("voiceConfig",
                                        new JSONObject().put("prebuiltVoiceConfig", new JSONObject().put("voiceName", voice)))));
                try (OutputStream os = c.getOutputStream()) { os.write(body.toString().getBytes("UTF-8")); }
                int code = c.getResponseCode();
                if (code == 429) { quota = true; continue; }
                if (code != 200) continue;
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                try (InputStream in = c.getInputStream()) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                }
                JSONObject r = new JSONObject(bo.toString("UTF-8"));
                org.json.JSONArray parts = r.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts");
                for (int i = 0; i < parts.length(); i++) {
                    JSONObject inl = parts.getJSONObject(i).optJSONObject("inlineData");
                    if (inl == null) continue;
                    byte[] pcm = android.util.Base64.decode(inl.getString("data"), android.util.Base64.DEFAULT);
                    int rate = 24000;
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("rate=(\\d+)").matcher(inl.optString("mimeType"));
                    if (m.find()) rate = Integer.parseInt(m.group(1));
                    if (pcm.length > 1000) return new Object[]{pcm, rate};
                }
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
        }
        if (quota) {
            String today = new java.text.SimpleDateFormat("yyyyMMdd", Store.TR).format(new java.util.Date());
            Store.prefs(ctx).edit().putString("warm_exhausted", today).apply();
        }
        return null;
    }

    private void phone(String text, int mySeq) {
        if (ttsState != 1) { finish(String.valueOf(mySeq)); return; }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, String.valueOf(mySeq));
    }

    private void play(File f, int mySeq) {
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(attrs());
            player.setDataSource(f.getAbsolutePath());
            player.setOnCompletionListener(mp -> { mp.release(); player = null; f.delete(); finish(String.valueOf(mySeq)); });
            player.setOnErrorListener((mp, w, e) -> { mp.release(); player = null; f.delete(); finish(String.valueOf(mySeq)); return true; });
            player.prepare();
            player.start();
        } catch (Exception e) {
            f.delete();
            if (current != null) phone(current.text, mySeq); else finish(String.valueOf(mySeq));
        }
    }

    private void finish(String id) {
        if (!String.valueOf(seq).equals(id)) return;
        Item done = current;
        current = null;
        busy = false;
        if (done != null && done.done != null) done.done.run();
        next();
        if (!busy) notifySpeaking(false);
    }

    /** ElevenLabs'ten ses dosyası ister; olmazsa null döner. */
    private File eleven(String text, String key, String voice) {
        HttpURLConnection c = null;
        try {
            URL u = new URL("https://api.elevenlabs.io/v1/text-to-speech/" + voice + "?output_format=mp3_44100_128");
            c = (HttpURLConnection) u.openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(8000);
            c.setReadTimeout(25000);
            c.setDoOutput(true);
            c.setRequestProperty("xi-api-key", key);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Accept", "audio/mpeg");
            JSONObject vs = new JSONObject();
            vs.put("stability", 0.45);
            vs.put("similarity_boost", 0.8);
            JSONObject body = new JSONObject();
            body.put("text", text);
            body.put("model_id", "eleven_flash_v2_5");
            body.put("voice_settings", vs);
            try (OutputStream os = c.getOutputStream()) { os.write(body.toString().getBytes("UTF-8")); }
            if (c.getResponseCode() != 200) return null;
            File f = new File(ctx.getCacheDir(), "say_" + System.nanoTime() + ".mp3");
            try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(f)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            return f.length() > 0 ? f : null;
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
