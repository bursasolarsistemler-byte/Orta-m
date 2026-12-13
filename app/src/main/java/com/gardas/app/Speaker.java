package com.gardas.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Gardaş'ın sesi. İki ücretsiz yol:
 * 1) Gemini sesi: Ankara ağzıyla, sıcak, samimi abi tonunda (ücretsiz Gemini anahtarıyla, kotalı).
 * 2) Telefonun Türkçe sesi: her zaman çalışır; Gemini kotası bitince ya da uzun okumalarda devreye girer.
 * Cümleleri sırayla söyler; stop() hepsini keser.
 */
public class Speaker implements TextToSpeech.OnInitListener {
    private static Speaker inst;

    public static synchronized Speaker get(Context c) {
        if (inst == null) inst = new Speaker(c.getApplicationContext());
        return inst;
    }

    public interface Listener { void onSpeaking(boolean on); }

    private static final int GEMINI_MAX = 1500;

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AtomicInteger gen = new AtomicInteger();
    private final AtomicInteger pending = new AtomicInteger();
    private final CountDownLatch ready = new CountDownLatch(1);
    private TextToSpeech tts;
    private volatile boolean ttsOk = false;
    private volatile boolean speaking = false;
    private volatile AudioTrack track;
    private volatile CountDownLatch ttsDone;
    private volatile String ttsId = "";
    private int seq = 0;
    public volatile boolean noVoice = false;
    /** Son konuşmada hangi ses kullanıldı (ayarlarda göstermek için). */
    public volatile String lastEngine = "";

    private Speaker(Context c) {
        ctx = c;
        tts = new TextToSpeech(c, this);
    }

    public void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    public void removeListener(Listener l) { listeners.remove(l); }
    public boolean isSpeaking() { return speaking; }

    private void setSpeaking(boolean on) {
        if (speaking == on) return;
        speaking = on;
        main.post(() -> { for (Listener l : listeners) { try { l.onSpeaking(on); } catch (Exception ignored) { } } });
    }

    @Override
    public void onInit(int status) {
        if (status == TextToSpeech.SUCCESS) {
            int r = tts.setLanguage(G.TR);
            noVoice = (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED);
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { release(id); }
                @Override public void onError(String id) { release(id); }
                @Override public void onStop(String id, boolean interrupted) { release(id); }
            });
            ttsOk = true;
        } else {
            noVoice = true;
        }
        ready.countDown();
    }

    private void release(String id) {
        CountDownLatch l = ttsDone;
        if (l != null && id != null && id.equals(ttsId)) l.countDown();
    }

    /** Söyler. Uzun metinleri parçalayıp sırayla okur. */
    public void say(String text) {
        if (text == null) return;
        String clean = text.replaceAll("[*#_`>]", " ").replaceAll("\\s+", " ").trim();
        if (clean.isEmpty()) return;
        boolean gem = G.p(ctx).getBoolean("gemini_voice", true) && !G.key(ctx).isEmpty()
                && clean.length() <= GEMINI_MAX && GeminiVoice.available();
        List<String> parts = split(clean, gem ? GEMINI_MAX : 900);
        final int myGen = gen.get();
        for (String part : parts) {
            pending.incrementAndGet();
            setSpeaking(true);
            worker.execute(() -> {
                try {
                    if (gen.get() == myGen) play(part, gem, myGen);
                } catch (Throwable ignored) {
                } finally {
                    if (pending.decrementAndGet() <= 0) { pending.set(0); setSpeaking(false); }
                }
            });
        }
    }

    /** Her şeyi susturur. */
    public void stop() {
        gen.incrementAndGet();
        AudioTrack t = track;
        if (t != null) { try { t.pause(); t.flush(); } catch (Exception ignored) { } }
        try { if (tts != null) tts.stop(); } catch (Exception ignored) { }
        CountDownLatch l = ttsDone;
        if (l != null) l.countDown();
        setSpeaking(false);
    }

    private void play(String text, boolean gem, int myGen) throws Exception {
        if (gem) {
            GeminiVoice.Audio a = GeminiVoice.fetch(ctx, text);
            if (gen.get() != myGen) return;
            if (a != null) { lastEngine = "Gemini sesi (" + GeminiVoice.voice(ctx) + ")"; playPcm(a, myGen); return; }
        }
        lastEngine = "Telefon sesi";
        phoneSpeak(text, myGen);
    }

    private void playPcm(GeminiVoice.Audio a, int myGen) throws Exception {
        int minBuf = AudioTrack.getMinBufferSize(a.rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(a.rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(Math.max(minBuf * 4, 16384))
                .build();
        track = t;
        try {
            t.play();
            int off = 0, n = a.pcm.length - (a.pcm.length % 2);
            while (off < n && gen.get() == myGen) {
                int w = t.write(a.pcm, off, Math.min(8192, n - off));
                if (w <= 0) break;
                off += w;
            }
            int frames = n / 2;
            long until = System.currentTimeMillis() + (frames * 1000L / a.rate) + 1500;
            while (gen.get() == myGen && t.getPlaybackHeadPosition() < frames && System.currentTimeMillis() < until) {
                Thread.sleep(40);
            }
        } finally {
            track = null;
            try { t.stop(); } catch (Exception ignored) { }
            t.release();
        }
    }

    private void phoneSpeak(String text, int myGen) throws Exception {
        ready.await(6, TimeUnit.SECONDS);
        if (!ttsOk || gen.get() != myGen) return;
        try {
            tts.setSpeechRate(G.p(ctx).getFloat("rate", 0.95f));
            tts.setPitch(G.p(ctx).getFloat("pitch", 0.88f));
            String vn = G.p(ctx).getString("phone_voice", "");
            if (!vn.isEmpty()) {
                for (Voice v : tts.getVoices()) if (v.getName().equals(vn)) { tts.setVoice(v); break; }
            }
        } catch (Exception ignored) { }
        CountDownLatch l = new CountDownLatch(1);
        ttsDone = l;
        ttsId = "g" + (++seq);
        int r = tts.speak(text, TextToSpeech.QUEUE_FLUSH, new Bundle(), ttsId);
        if (r != TextToSpeech.SUCCESS) return;
        l.await(10, TimeUnit.MINUTES);
    }

    /** Telefondaki Türkçe sesler (ayarlarda seçmek için). */
    public List<String> phoneVoices() {
        List<String> out = new ArrayList<>();
        try {
            if (!ttsOk) return out;
            for (Voice v : tts.getVoices()) {
                if (v.getLocale() != null && "tr".equals(v.getLocale().getLanguage())
                        && !v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) out.add(v.getName());
            }
            Collections.sort(out);
        } catch (Exception ignored) { }
        return out;
    }

    /** Uzun metni cümle sınırlarından parçalar. */
    static List<String> split(String s, int max) {
        List<String> out = new ArrayList<>();
        while (s.length() > max) {
            int cut = -1;
            for (String p : new String[]{". ", "? ", "! ", "; ", ", ", " "}) {
                int i = s.lastIndexOf(p, max);
                if (i > max / 3) { cut = i + 1; break; }
            }
            if (cut <= 0) cut = max;
            out.add(s.substring(0, cut).trim());
            s = s.substring(cut).trim();
        }
        if (!s.isEmpty()) out.add(s);
        return out;
    }
}
