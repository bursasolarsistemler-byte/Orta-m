package com.ortagim.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.List;

public class SettingsActivity extends Activity {
    private SharedPreferences p;
    private TextView voiceLabel;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        p = Store.prefs(this);
        ScrollView sv = new ScrollView(this);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        l.setPadding(pad, pad, pad, pad);
        sv.setBackgroundColor(Color.BLACK);
        sv.addView(l);

        l.addView(head("Ses (ücretsiz, telefonun kendi sesi)"));
        voiceLabel = text("");
        l.addView(voiceLabel);
        updateVoiceLabel();
        Button pick = new Button(this);
        pick.setText("Türkçe ses seç");
        pick.setOnClickListener(v -> pickVoice());
        l.addView(pick);

        l.addView(text("Ses tonu (sola: kalın, sağa: ince)"));
        l.addView(slider("pitch", 0.9f, 0.5f, 1.5f));
        l.addView(text("Konuşma hızı"));
        l.addView(slider("rate", 1.0f, 0.6f, 1.6f));

        Button test = new Button(this);
        test.setText("Sesi dene");
        test.setOnClickListener(v -> Speaker.get(this).say("Eee gardaşım, nasılsın? Ortağın burada, söyle bakalım ne lazım?"));
        l.addView(test);

        Button more = new Button(this);
        more.setText("Daha fazla Türkçe ses indir");
        more.setOnClickListener(v -> {
            try { startActivity(new Intent("com.android.settings.TTS_SETTINGS")); }
            catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
        });
        l.addView(more);

        l.addView(head("Mesajlar (sadece WhatsApp, Instagram, Facebook)"));
        l.addView(check("Mesaj gelince sesli haber ver", "announce", true));
        l.addView(check("Mesajın içeriğini de hemen oku", "read_content", false));
        l.addView(check("Uygulama açılınca beni dinlemeye başla", "auto_listen", true));
        l.addView(text("Banka ve ödeme uygulamalarına hiçbir şekilde erişilmez, açılmaz."));

        l.addView(head("İzinler"));
        Button notif = new Button(this);
        notif.setText("Bildirim erişimi (mesajları duymak için)");
        notif.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        l.addView(notif);
        Button app = new Button(this);
        app.setText("Uygulama bilgisi (kısıtlı ayarlara izin ver)");
        app.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName()))));
        l.addView(app);
        if (Build.VERSION.SDK_INT >= 31) {
            Button al = new Button(this);
            al.setText("Tam zamanlı alarm izni (hatırlatmalar için)");
            al.setOnClickListener(v -> {
                try { startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + getPackageName()))); }
                catch (Exception e) { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); }
            });
            l.addView(al);
        }
        setContentView(sv);
    }

    private void updateVoiceLabel() {
        String v = p.getString("tts_voice", "");
        voiceLabel.setText("Seçili ses: " + (v.isEmpty() ? "telefonun varsayılan Türkçe sesi" : v));
    }

    private void pickVoice() {
        List<String> voices = Speaker.get(this).turkishVoices();
        if (voices.isEmpty()) {
            new AlertDialog.Builder(this).setMessage("Telefonda Türkçe ses bulunamadı. \"Daha fazla Türkçe ses indir\" ile Google konuşma motorundan Türkçe'yi indir.")
                    .setPositiveButton("Tamam", null).show();
            return;
        }
        String[] items = new String[voices.size()];
        for (int i = 0; i < items.length; i++) items[i] = "Ses " + (i + 1) + "  (" + voices.get(i) + ")";
        new AlertDialog.Builder(this).setTitle("Dokun, dinle; beğendiğinde kalır")
                .setItems(items, (d, w) -> {
                    p.edit().putString("tts_voice", voices.get(w)).apply();
                    Speaker.get(this).applyVoice();
                    updateVoiceLabel();
                    Speaker.get(this).say("Gardaşım, bu ses nasıl? Beğenmezsen başkasını seç.");
                })
                .setNegativeButton("Kapat", null).show();
    }

    private SeekBar slider(String key, float def, float min, float max) {
        SeekBar s = new SeekBar(this);
        s.setMax(100);
        s.setProgress((int) ((p.getFloat(key, def) - min) / (max - min) * 100));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int v, boolean u) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                p.edit().putFloat(key, min + (max - min) * sb.getProgress() / 100f).apply();
                Speaker.get(SettingsActivity.this).applyVoice();
                Speaker.get(SettingsActivity.this).say("Böyle mi gardaş?");
            }
        });
        return s;
    }

    private TextView head(String t) {
        TextView v = text(t);
        v.setTextColor(Color.parseColor("#3DFF8A"));
        v.setTextSize(18);
        v.setPadding(0, 30, 0, 8);
        return v;
    }

    private TextView text(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(Color.LTGRAY);
        v.setTextSize(14);
        return v;
    }

    private CheckBox check(String t, String key, boolean def) {
        CheckBox c = new CheckBox(this);
        c.setText(t);
        c.setTextColor(Color.WHITE);
        c.setChecked(p.getBoolean(key, def));
        c.setOnCheckedChangeListener((v, on) -> p.edit().putBoolean(key, on).apply());
        return c;
    }
}
