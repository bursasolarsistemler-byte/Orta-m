package com.gardas.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;

/**
 * Arka planda dinler (ekran açıkken, başka uygulamadayken de).
 * Aktifken sadece "gardaş" diye seslenince cevap verir; devre dışıyken sadece "gardaş aktif ol"u bekler.
 * Manuel tuşla kapatılınca bu servis tamamen durur, mikrofon kapanır.
 */
public class VoiceService extends Service implements RecognitionListener {
    public static volatile boolean running = false;
    public static volatile boolean hearing = false;
    private static final int NOTIF_ID = 77;

    private final Handler h = new Handler(Looper.getMainLooper());
    private SpeechRecognizer sr;
    private boolean listening = false;
    private int errors = 0;
    private Speaker.Listener spk;
    private final Runnable listenR = this::listenNow;

    public static void start(Context c) {
        try { c.startForegroundService(new Intent(c, VoiceService.class)); } catch (Exception ignored) { }
    }

    public static void stop(Context c) {
        c.stopService(new Intent(c, VoiceService.class));
    }

    private boolean screenOn() {
        try {
            PowerManager pm = getSystemService(PowerManager.class);
            return pm == null || pm.isInteractive();
        } catch (Exception e) {
            return true;
        }
    }

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) pause();
            else { h.removeCallbacks(listenR); h.postDelayed(listenR, 600); }
        }
    };

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("listen", "Gardaş dinliyor", NotificationManager.IMPORTANCE_LOW));
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Intent off = new Intent(this, VoiceService.class).setAction("off");
        Notification n = new Notification.Builder(this, "listen")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Gardaş açık")
                .setContentText("\"Gardaş\" diye seslen reis. Kapatmak için dokun.")
                .setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(this, 1, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .addAction(new Notification.Action.Builder(null, "Kapat",
                        PendingIntent.getService(this, 2, off, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)).build())
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            else startForeground(NOTIF_ID, n);
        } catch (Exception e) {
            stopSelf();
            return;
        }
        running = true;
        spk = on -> {
            if (on) pause();
            else { h.removeCallbacks(listenR); h.postDelayed(listenR, 400); }
        };
        Speaker.get(this).addListener(spk);
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(screen, f);
        h.post(listenR);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "off".equals(intent.getAction())) {
            G.setPower(this, false);
            Core.get(this).say("Kapandım reis.", false);
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    private void createRecognizer() {
        if (sr != null) { try { sr.destroy(); } catch (Exception ignored) { } sr = null; }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return;
        sr = SpeechRecognizer.createSpeechRecognizer(this);
        sr.setRecognitionListener(this);
    }

    private void listenNow() {
        if (!running || listening) return;
        if (!screenOn()) { hearing = false; return; }
        if (Speaker.get(this).isSpeaking()) return;
        if (sr == null) createRecognizer();
        if (sr == null) { h.postDelayed(listenR, 10000); return; }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR");
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "tr-TR");
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L);
        try {
            sr.startListening(i);
            listening = true;
            hearing = true;
        } catch (Exception e) {
            listening = false;
            createRecognizer();
            h.postDelayed(listenR, 1500);
        }
    }

    private void pause() {
        h.removeCallbacks(listenR);
        if (sr != null && listening) { try { sr.cancel(); } catch (Exception ignored) { } }
        listening = false;
        hearing = false;
    }

    private void again(long delay) {
        listening = false;
        hearing = false;
        h.removeCallbacks(listenR);
        h.postDelayed(listenR, delay);
    }

    @Override
    public void onResults(Bundle b) {
        errors = 0;
        ArrayList<String> r = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        again(300);
        if (r != null && !r.isEmpty()) Core.get(this).heard(r);
    }

    @Override
    public void onError(int e) {
        listening = false;
        hearing = false;
        if (e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { G.setPower(this, false); stopSelf(); return; }
        if (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) { again(200); return; }
        errors++;
        if (e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || e == SpeechRecognizer.ERROR_CLIENT) createRecognizer();
        again(Math.min(10000, 800L * errors));
    }

    @Override public void onReadyForSpeech(Bundle p) { }
    @Override public void onBeginningOfSpeech() { }
    @Override public void onRmsChanged(float v) { }
    @Override public void onBufferReceived(byte[] b) { }
    @Override public void onEndOfSpeech() { }
    @Override public void onPartialResults(Bundle b) { }
    @Override public void onEvent(int t, Bundle b) { }

    @Override
    public void onDestroy() {
        running = false;
        hearing = false;
        h.removeCallbacksAndMessages(null);
        if (spk != null) Speaker.get(this).removeListener(spk);
        try { unregisterReceiver(screen); } catch (Exception ignored) { }
        if (sr != null) { try { sr.destroy(); } catch (Exception ignored) { } }
        super.onDestroy();
    }
}
