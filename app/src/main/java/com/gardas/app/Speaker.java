package com.gardas.app;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Ücretsiz ses: telefonun kendi Türkçe konuşma motoru. */
public class Speaker implements TextToSpeech.OnInitListener {
    private static Speaker inst;

    public static synchronized Speaker get(Context c) {
        if (inst == null) inst = new Speaker(c.getApplicationContext());
        return inst;
    }

    public interface Listener { void onSpeaking(boolean on); }

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<String> pending = new ArrayList<>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private TextToSpeech tts;
    private boolean ready = false;
    private volatile boolean speaking = false;
    private String lastId = "";
    private int seq = 0;
    public volatile boolean noVoice = false;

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
        for (Listener l : listeners) { try { l.onSpeaking(on); } catch (Exception ignored) { } }
    }

    @Override
    public void onInit(int status) {
        main.post(() -> {
            if (status != TextToSpeech.SUCCESS) { noVoice = true; return; }
            int r = tts.setLanguage(G.TR);
            noVoice = (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED);
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { main.post(() -> setSpeaking(true)); }
                @Override public void onDone(String id) { main.post(() -> { if (id.equals(lastId)) setSpeaking(false); }); }
                @Override public void onError(String id) { main.post(() -> { if (id.equals(lastId)) setSpeaking(false); }); }
            });
            ready = true;
            for (String s : pending) say(s);
            pending.clear();
        });
    }

    public void say(String text) {
        if (text == null || text.trim().isEmpty()) return;
        main.post(() -> {
            if (!ready) { pending.add(text); return; }
            try {
                tts.setSpeechRate(G.p(ctx).getFloat("rate", 1.0f));
                tts.setPitch(G.p(ctx).getFloat("pitch", 0.9f));
            } catch (Exception ignored) { }
            String clean = text.replaceAll("[*#_`>]", " ").replaceAll("\\s+", " ").trim();
            int max = 3900;
            try { max = Math.min(max, TextToSpeech.getMaxSpeechInputLength() - 10); } catch (Exception ignored) { }
            if (clean.length() > max) clean = clean.substring(0, max);
            lastId = "g" + (++seq);
            setSpeaking(true);
            int r = tts.speak(clean, TextToSpeech.QUEUE_ADD, new Bundle(), lastId);
            if (r != TextToSpeech.SUCCESS) setSpeaking(false);
        });
    }

    public void stop() {
        main.post(() -> {
            try { if (tts != null) tts.stop(); } catch (Exception ignored) { }
            setSpeaking(false);
        });
    }
}
