package com.ortagim.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;

/**
 * Arka planda sürekli dinler. "Ortağım" duyunca asistana iletir.
 * Ortağım konuşurken kendini duymamak için dinlemeyi durdurur.
 */
public class VoiceService extends Service implements RecognitionListener {
    public static volatile boolean running = false;
    public static volatile boolean hearing = false;
    private static final int NOTIF_ID = 77;

    private final Handler h = new Handler(Looper.getMainLooper());
    private SpeechRecognizer sr;
    private boolean onDevice = false;
    private boolean listening = false;
    private int errors = 0;
    private Speaker.Listener spk;
    private final Runnable listenR = this::listenNow;
    private static final long CARE_MS = 2 * 60 * 60 * 1000L;
    private final Runnable care = new Runnable() {
        @Override public void run() {
            int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
            if (Store.prefs(VoiceService.this).getBoolean("care", true) && canListen() && hour >= 9 && hour < 23) {
                Assistant.get(VoiceService.this).careNudge();
            }
            h.postDelayed(this, CARE_MS);
        }
    };

    /** Ekran açık ve kilit açıkken dinle; kilit ekranında devre dışı. */
    private boolean canListen() {
        try {
            android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
            android.app.KeyguardManager km = getSystemService(android.app.KeyguardManager.class);
            return (pm == null || pm.isInteractive()) && (km == null || !km.isKeyguardLocked());
        } catch (Exception e) {
            return true;
        }
    }

    private final android.content.BroadcastReceiver screen = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(a)) { pause(); Speaker.get(c).stop(); }
            else { h.removeCallbacks(listenR); h.postDelayed(listenR, 600); }
        }
    };

    public static void start(Context c) {
        try { c.startForegroundService(new Intent(c, VoiceService.class)); } catch (Exception ignored) { }
    }

    public static void stop(Context c) {
        c.stopService(new Intent(c, VoiceService.class));
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("listen", "Ortağım dinliyor", NotificationManager.IMPORTANCE_MIN));
        Intent stopI = new Intent(this, VoiceService.class).setAction("stop");
        Notification n = new Notification.Builder(this, "listen")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Ortağım dinliyor")
                .setContentText("Ekran açıkken \"Ortağım\" de, hemen cevap vereyim.")
                .setOngoing(true)
                .setContentIntent(Store.cmdIntent(this, "", 30))
                .addAction(new Notification.Action.Builder(null, "Dinlemeyi kapat",
                        PendingIntent.getService(this, 31, stopI, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)).build())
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
            else { h.removeCallbacks(listenR); h.postDelayed(listenR, 350); }
        };
        Speaker.get(this).addListener(spk);
        android.content.IntentFilter f = new android.content.IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(screen, f);
        h.post(listenR);
        h.postDelayed(care, CARE_MS);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) {
            Store.prefs(this).edit().putBoolean("always_listen", false).apply();
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    private void createRecognizer() {
        if (sr != null) { try { sr.destroy(); } catch (Exception ignored) { } sr = null; }
        onDevice = false;
        try {
            if (Build.VERSION.SDK_INT >= 31 && !Store.prefs(this).getBoolean("no_ondevice", false)
                    && SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
                sr = SpeechRecognizer.createOnDeviceSpeechRecognizer(this);
                onDevice = true;
            }
        } catch (Exception ignored) { sr = null; onDevice = false; }
        if (sr == null) {
            if (!SpeechRecognizer.isRecognitionAvailable(this)) return;
            sr = SpeechRecognizer.createSpeechRecognizer(this);
        }
        sr.setRecognitionListener(this);
    }

    private void listenNow() {
        if (!running || listening) return;
        if (!canListen()) { hearing = false; return; } // kilit açılınca yeniden başlar
        if (Speaker.get(this).isSpeaking()) return;
        if (sr == null) createRecognizer();
        if (sr == null) { h.postDelayed(listenR, 10000); return; }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR");
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "tr-TR");
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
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
        if (r != null && !r.isEmpty()) {
            String pick = r.get(0);
            for (String x : r) if (x != null && x.toLowerCase(Store.TR).contains("ortağ")) { pick = x; break; }
            final String said = pick;
            Assistant.get(this).onHeard(said, true);
        }
        again(250);
    }

    @Override
    public void onError(int e) {
        listening = false;
        hearing = false;
        if (e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { stopSelf(); return; }
        if (onDevice && (e == 12 || e == 13 || e == SpeechRecognizer.ERROR_CLIENT || e == SpeechRecognizer.ERROR_SERVER)) {
            // Telefonda çevrimdışı Türkçe yoksa Google'ın normal tanımasına geç
            Store.prefs(this).edit().putBoolean("no_ondevice", true).apply();
            createRecognizer();
            again(500);
            return;
        }
        if (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) { again(150); return; }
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
