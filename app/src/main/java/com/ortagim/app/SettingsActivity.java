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
import android.widget.EditText;
import android.text.InputType;
import org.json.JSONArray;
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

        l.addView(check("Sıcak ses (Gemini, ücretsiz) — Gemini anahtarı gerekir", "warm_voice", true));
        warmLabel = text("");
        l.addView(warmLabel);
        updateWarmLabel();
        Button warmPick = new Button(this);
        warmPick.setText("Sıcak ses karakteri seç");
        warmPick.setOnClickListener(v -> pickWarm());
        l.addView(warmPick);
        l.addView(text("Sıcak sesin günlük ücretsiz kotası dolarsa o gün telefonun sesiyle devam eder.\nTelefon sesi ayarları:"));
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

        l.addView(head("Muhabbet beyni (ücretsiz)"));
        l.addView(text("Muhabbet edip seni hatırlayabilmem için ücretsiz Google Gemini anahtarı lazım. Kart istemez, para ödemezsin.\n"
                + "1) Aşağıdaki butona bas, Google hesabınla gir.\n"
                + "2) \"Create API key\" (API anahtarı oluştur) de, çıkan anahtarı kopyala.\n"
                + "3) Buraya yapıştır, Kaydet'e bas.\n"
                + "Not: Ücretsiz katmanda Google konuşmaları ürünlerini geliştirmek için kullanabilir; çok özel bilgileri paylaşmamak iyi olur."));
        Button getKey = new Button(this);
        getKey.setText("Ücretsiz anahtar al (Google AI Studio)");
        getKey.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))));
        l.addView(getKey);
        EditText key = new EditText(this);
        key.setHint("Anahtarı buraya yapıştır");
        key.setHintTextColor(Color.GRAY);
        key.setTextColor(Color.WHITE);
        key.setSingleLine(true);
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        key.setText(p.getString("gemini_key", ""));
        l.addView(key);
        Button saveKey = new Button(this);
        saveKey.setText("Kaydet");
        saveKey.setOnClickListener(v -> {
            p.edit().putString("gemini_key", key.getText().toString().trim()).apply();
            Speaker.get(this).say("Tamamdır gardaş, artık muhabbet edebiliriz.");
        });
        l.addView(saveKey);

        l.addView(head("Hafıza"));
        memLabel = text("");
        l.addView(memLabel);
        updateMemLabel();
        Button showMem = new Button(this);
        showMem.setText("Neleri hatırlıyor? (silmek için dokun)");
        showMem.setOnClickListener(v -> showMemory());
        l.addView(showMem);
        Button wipe = new Button(this);
        wipe.setText("Hafızayı tamamen sil");
        wipe.setOnClickListener(v -> new AlertDialog.Builder(this).setMessage("Ortağım seninle ilgili her şeyi unutacak. Emin misin?")
                .setPositiveButton("Sil", (d, w) -> { Brain.wipe(this); updateMemLabel(); })
                .setNegativeButton("Vazgeç", null).show());
        l.addView(wipe);

        l.addView(head("Mesajlar (sadece WhatsApp, Instagram, Facebook)"));
        l.addView(check("Mesaj gelince sesli haber ver", "announce", true));
        l.addView(check("Mesajın içeriğini de hemen oku", "read_content", false));
        l.addView(check("Hep dinle: \"Ortağım\" deyince cevap ver (sadece ekran açıkken)", "always_listen", true));
        l.addView(check("Kendiliğinden ilgilensin (2 saatte bir su/mola hatırlatması)", "care", true));
        l.addView(text("Banka ve ödeme uygulamalarına hiçbir şekilde erişilmez, açılmaz."));

        l.addView(head("İzinler"));
        Button wa = new Button(this);
        wa.setText("WhatsApp gönder yardımcısı (sesle gönder)");
        wa.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setMessage("Açılan listede \"Ortağım WhatsApp gönder yardımcısı\"nı bulup aç. Bu yardımcı sadece WhatsApp ekranını görür ve sadece sen \"gönder\" dediğinde Gönder tuşuna basar. Bankalara ve diğer uygulamalara erişmez.\n\nAçılmazsa önce Uygulama bilgisi > ⋮ > \"Kısıtlı ayarlara izin ver\" yap.")
                .setPositiveButton("Ayara git", (d, w) -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
                .setNegativeButton("Vazgeç", null).show());
        l.addView(wa);
        Button ov = new Button(this);
        ov.setText("Diğer uygulamaların üzerinde göster");
        ov.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        l.addView(ov);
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

    private TextView memLabel, warmLabel;
    private static final String[][] WARM = {
            {"Achird", "Samimi, arkadaş canlısı (önerilen)"}, {"Umbriel", "Rahat, sakin"}, {"Sadachbia", "Neşeli, canlı"},
            {"Algenib", "Kalın, tok"}, {"Charon", "Ağırbaşlı, net"}, {"Puck", "Enerjik"}};

    private void updateWarmLabel() {
        String v = p.getString("warm_name", "Achird");
        String d = v;
        for (String[] w : WARM) if (w[0].equals(v)) d = w[0] + " – " + w[1];
        warmLabel.setText("Sıcak ses karakteri: " + d);
    }

    private void pickWarm() {
        String[] items = new String[WARM.length];
        for (int i = 0; i < WARM.length; i++) items[i] = WARM[i][0] + " – " + WARM[i][1];
        new AlertDialog.Builder(this).setTitle("Dokun, dinle")
                .setItems(items, (d, w) -> {
                    p.edit().putString("warm_name", WARM[w][0]).putString("warm_exhausted", "").apply();
                    updateWarmLabel();
                    Speaker.get(this).say("Eee gardaşım, bu ses nasıl? Beğendiysen böyle kalsın, beğenmediysen başkasını seç.");
                })
                .setNegativeButton("Kapat", null).show();
    }

    private void updateMemLabel() {
        org.json.JSONObject m = Brain.load(this);
        JSONArray f = m.optJSONArray("facts"), j = m.optJSONArray("jokes");
        memLabel.setText("Hatırladığı bilgi: " + (f == null ? 0 : f.length()) + ", ortak espri: " + (j == null ? 0 : j.length())
                + ", muhabbet sayısı: " + m.optInt("talks") + ". Hafıza sadece bu telefonda durur.");
    }

    private void showMemory() {
        org.json.JSONObject m = Brain.load(this);
        JSONArray f = m.optJSONArray("facts"), j = m.optJSONArray("jokes");
        int nf = f == null ? 0 : f.length(), nj = j == null ? 0 : j.length();
        if (nf + nj == 0) {
            new AlertDialog.Builder(this).setMessage("Henüz bir şey hatırlamıyor. Muhabbet ettikçe öğrenecek.").setPositiveButton("Tamam", null).show();
            return;
        }
        String[] items = new String[nf + nj];
        for (int i = 0; i < nf; i++) items[i] = "• " + f.optString(i);
        for (int i = 0; i < nj; i++) items[nf + i] = "😄 " + j.optString(i);
        new AlertDialog.Builder(this).setTitle("Silmek istediğine dokun")
                .setItems(items, (d, w) -> {
                    if (w < nf) Brain.removeFact(this, "facts", w); else Brain.removeFact(this, "jokes", w - nf);
                    updateMemLabel();
                })
                .setNegativeButton("Kapat", null).show();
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
