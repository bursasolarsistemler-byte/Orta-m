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
            current = null;
            busy = false;
            notifySpeaking(false);
        });
    }

    private void next() {
        if (busy || queue.isEmpty()) return;
        String key = Store.prefs(ctx).getString("api_key", "").trim();
        if (key.isEmpty() && ttsState == 0) return; // telefon sesi hazır olunca devam
        busy = true;
        notifySpeaking(true);
        current = queue.poll();
        final int mySeq = ++seq;
        final Item it = current;
        if (!key.isEmpty()) {
            String voice = Store.prefs(ctx).getString("voice_id", Store.DEFAULT_VOICE).trim();
            if (voice.isEmpty()) voice = Store.DEFAULT_VOICE;
            final String v = voice;
            net.execute(() -> {
                File f = eleven(it.text, key, v);
                main.post(() -> {
                    if (mySeq != seq) return;
                    if (f != null) play(f, mySeq); else phone(it.text, mySeq);
                });
            });
        } else {
            phone(it.text, mySeq);
        }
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
