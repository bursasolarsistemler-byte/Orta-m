package com.gardas.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity implements Core.Ui {
    private static final int REQ_PERM = 1, REQ_SPEECH = 2, REQ_PDF = 3;
    private static final int CYAN = 0xFF00E5FF, GREEN = 0xFF39FF14, ORANGE = 0xFFFF9E40, GRAY = 0xFF7A8A8A;

    private FaceView face;
    private TextView status, logView;
    private ScrollView logScroll;
    private Button power, mic;
    private EditText input;
    private final SpannableStringBuilder logText = new SpannableStringBuilder();

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);

        // üst satır
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(12), dp(8), dp(8), dp(4));
        TextView title = new TextView(this);
        title.setText("GARDAŞ");
        title.setTextColor(CYAN);
        title.setTextSize(22);
        title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(small("Notlar", v -> showNotes()));
        top.addView(small("Hafıza", v -> showMemory()));
        top.addView(small("Ayarlar", v -> showSettings()));
        root.addView(top);

        status = new TextView(this);
        status.setTextColor(GRAY);
        status.setTextSize(13);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(8), 0, dp(8), dp(2));
        root.addView(status);

        face = new FaceView(this);
        face.setOnClickListener(v -> Speaker.get(this).stop());
        root.addView(face, new LinearLayout.LayoutParams(-1, 0, 1.15f));

        // açma/kapama + mikrofon
        LinearLayout ctl = new LinearLayout(this);
        ctl.setPadding(dp(12), dp(6), dp(12), dp(6));
        power = new Button(this);
        power.setTextSize(16);
        power.setTypeface(Typeface.DEFAULT_BOLD);
        power.setAllCaps(false);
        power.setOnClickListener(v -> togglePower());
        ctl.addView(power, new LinearLayout.LayoutParams(0, dp(54), 1));
        mic = new Button(this);
        mic.setText("🎤 Konuş");
        mic.setTextSize(16);
        mic.setAllCaps(false);
        mic.setTextColor(Color.BLACK);
        mic.setBackground(round(CYAN, CYAN));
        mic.setOnClickListener(v -> pushToTalk());
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(0, dp(54), 0.8f);
        mp.leftMargin = dp(8);
        ctl.addView(mic, mp);
        Button pdf = new Button(this);
        pdf.setText("📄 PDF");
        pdf.setTextSize(15);
        pdf.setAllCaps(false);
        pdf.setTextColor(Color.BLACK);
        pdf.setBackground(round(ORANGE, ORANGE));
        pdf.setOnClickListener(v -> pickPdf());
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(0, dp(54), 0.6f);
        pp.leftMargin = dp(8);
        ctl.addView(pdf, pp);
        root.addView(ctl);

        // sohbet
        logScroll = new ScrollView(this);
        logView = new TextView(this);
        logView.setTextColor(0xFFDDEEEE);
        logView.setTextSize(15);
        logView.setPadding(dp(14), dp(6), dp(14), dp(6));
        logView.setTextIsSelectable(true);
        logScroll.addView(logView);
        root.addView(logScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        // yazma satırı
        LinearLayout row = new LinearLayout(this);
        row.setPadding(dp(10), dp(4), dp(10), dp(10));
        row.setGravity(Gravity.CENTER_VERTICAL);
        input = new EditText(this);
        input.setHint("Gardaş'a yaz reis...");
        input.setHintTextColor(0xFF557777);
        input.setTextColor(Color.WHITE);
        input.setBackground(round(0xFF0B1A1C, 0xFF1F4A50));
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setOnEditorActionListener((v, id, e) -> {
            if (e == null || e.getAction() == android.view.KeyEvent.ACTION_DOWN) send();
            return true;
        });
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        Button go = new Button(this);
        go.setText("Gönder");
        go.setAllCaps(false);
        go.setTextColor(Color.BLACK);
        go.setBackground(round(GREEN, GREEN));
        go.setOnClickListener(v -> send());
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-2, dp(46));
        gp.leftMargin = dp(8);
        row.addView(go, gp);
        root.addView(row);

        setContentView(root);
        askPermissions();

        if (G.log(this).length() == 0) {
            String hi = "Hoş geldin reis! Ben Gardaş. Yukarıdaki tuşla beni aç; sonra \"gardaş\" diye seslen. "
                    + "\"Gardaş devre dışı ol\" dersen sadece uyanma sözünü beklerim, \"gardaş aktif ol\" dersen dönerim. "
                    + "Not alırım, WhatsApp mesajlarını okuyup senin dediğini cevap yazarım, inverter hata kodlarını bilirim. PDF tuşuyla dosya verirsen okurum, analiz ederim. "
                    + "Muhabbet için Ayarlar'a ücretsiz Gemini anahtarını gir.";
            G.addLog(this, Core.BOT, hi);
        }
    }

    private Button small(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setTextColor(CYAN);
        b.setBackground(round(0x00000000, 0xFF1F4A50));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(10), 0, dp(10), 0);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(36));
        p.leftMargin = dp(6);
        b.setLayoutParams(p);
        return b;
    }

    private GradientDrawable round(int bg, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadius(dp(14));
        g.setStroke(dp(1.5f), stroke);
        return g;
    }

    @Override
    protected void onResume() {
        super.onResume();
        Core.get(this).ui = this;
        renderLog();
        onState();
        if (G.power(this) && hasMic() && !VoiceService.running) VoiceService.start(this);
    }

    @Override
    protected void onPause() {
        Core c = Core.get(this);
        if (c.ui == this) c.ui = null;
        super.onPause();
    }

    // ------------------------------------------------------------------
    private boolean hasMic() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private void askPermissions() {
        List<String> need = new ArrayList<>();
        if (!hasMic()) need.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), REQ_PERM);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (G.power(this) && hasMic() && !VoiceService.running) VoiceService.start(this);
    }

    private void togglePower() {
        if (G.power(this)) {
            G.setPower(this, false);
            VoiceService.stop(this);
            Speaker.get(this).stop();
            Core.get(this).say("Kapattın reis, mikrofonum kapalı. Tuşa basınca dönerim.", false);
        } else {
            if (!hasMic()) { askPermissions(); Toast.makeText(this, "Önce mikrofon iznini ver reis", Toast.LENGTH_LONG).show(); return; }
            G.setPower(this, true);
            G.setActive(this, true);
            VoiceService.start(this);
            Core.get(this).say("Aktif oldum reis. Bana gardaş diye seslen.");
            if (!waAllowed()) Core.get(this).say("WhatsApp mesajlarını okuyabilmem için Ayarlar'dan WhatsApp izni ver reis.", false);
        }
        onState();
    }

    private void pickPdf() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf");
        try { startActivityForResult(i, REQ_PDF); }
        catch (ActivityNotFoundException e) { Toast.makeText(this, "Dosya seçici açılamadı reis", Toast.LENGTH_LONG).show(); }
    }

    private void loadPdf(Uri uri) {
        String name = "belge.pdf";
        try (android.database.Cursor cur = getContentResolver().query(uri, null, null, null, null)) {
            if (cur != null && cur.moveToFirst()) {
                int ix = cur.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (ix >= 0) name = cur.getString(ix);
            }
        } catch (Exception ignored) { }
        final String fname = name;
        new Thread(() -> {
            String err = null;
            try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                 java.io.OutputStream out = new java.io.FileOutputStream(Brain.docFile(this) + ".tmp")) {
                byte[] b = new byte[65536];
                int n, total = 0;
                while ((n = in.read(b)) > 0) {
                    total += n;
                    if (total > Brain.MAX_PDF) { err = "Reis, bu PDF 14 MB'tan büyük, bana ağır gelir. Daha küçüğünü seç."; break; }
                    out.write(b, 0, n);
                }
            } catch (Exception e) {
                err = "Reis, dosyayı açamadım.";
            }
            java.io.File tmp = new java.io.File(Brain.docFile(this) + ".tmp");
            if (err == null) {
                Brain.docFile(this).delete();
                tmp.renameTo(Brain.docFile(this));
                G.p(this).edit().putString("doc_name", fname).apply();
            } else tmp.delete();
            final String e2 = err;
            runOnUiThread(() -> {
                if (e2 != null) { Core.get(this).say(e2); return; }
                Core.get(this).pdfLoaded(fname);
                showDocMenu(fname);
            });
        }).start();
    }

    private void showDocMenu(String name) {
        new AlertDialog.Builder(this).setTitle("📄 " + name)
                .setItems(new String[]{"🔊 Baştan sona sesli oku", "🧠 Özetle ve analiz et", "❓ Soru sor (yaz ya da söyle)"}, (d, w) -> {
                    Core c = Core.get(this);
                    if (w == 0) c.doc(Brain.DOC_READ, null, true);
                    else if (w == 1) c.doc(Brain.DOC_ANALYZE, null, true);
                    else { input.setHint("Belgeyle ilgili sorunu yaz reis..."); input.requestFocus(); }
                })
                .setNegativeButton("Sonra", null).show();
    }

    private void pushToTalk() {
        if (Speaker.get(this).isSpeaking()) { Speaker.get(this).stop(); return; }
        Speaker.get(this).stop();
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR");
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "tr-TR");
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Söyle reis");
        try {
            startActivityForResult(i, REQ_SPEECH);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Telefonda konuşma tanıma yok. Google uygulamasını güncelle reis.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_PDF && res == RESULT_OK && data != null && data.getData() != null) {
            loadPdf(data.getData());
            return;
        }
        if (req == REQ_SPEECH && res == RESULT_OK && data != null) {
            ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (r != null && !r.isEmpty()) Core.get(this).typed(r.get(0), true);
        }
    }

    private void send() {
        String t = input.getText().toString().trim();
        if (t.isEmpty()) return;
        input.setText("");
        boolean docQ = input.getHint() != null && input.getHint().toString().startsWith("Belge") && Brain.hasDoc(this);
        input.setHint("Gardaş'a yaz reis...");
        if (docQ) { Core.get(this).typed("belge: " + t, G.p(this).getBoolean("voice_typed", true)); return; }
        Core.get(this).typed(t, G.p(this).getBoolean("voice_typed", true));
    }

    // ------------------------------------------------------------------
    // Core.Ui
    @Override
    public void onLog(String who, String text) {
        append(who, text);
        scrollDown();
    }

    @Override
    public void onState() {
        boolean on = G.power(this), act = G.active(this);
        mic.setText(Speaker.get(this).isSpeaking() ? "■ Sus" : "🎤 Konuş");
        if (!on) {
            power.setText("○ KAPALI");
            power.setTextColor(GRAY);
            power.setBackground(round(0xFF101414, 0xFF3A4444));
            status.setText("Kapalıyım, mikrofon kapalı. Açmak için KAPALI tuşuna bas. Yazarak da konuşabilirsin.");
        } else if (!act) {
            power.setText("◐ DEVRE DIŞI");
            power.setTextColor(0xFF6FA8FF);
            power.setBackground(round(0xFF0A1424, 0xFF2F7BDB));
            status.setText("Uykudayım reis. \"Gardaş aktif ol\" de uyanırım. Tamamen kapatmak için tuşa bas.");
        } else {
            power.setText("● AKTİF");
            power.setTextColor(GREEN);
            power.setBackground(round(0xFF071A08, GREEN));
            status.setText(Core.get(this).thinking ? "Düşünüyorum reis..." : "Dinliyorum. \"Gardaş\" diye seslen. Kapatmak için tuşa bas.");
        }
    }

    /** fullScroll odağı kaydırıyor; onun yerine sadece aşağı kaydır, imleç yazı kutusunda kalsın. */
    private void scrollDown() {
        logScroll.post(() -> logScroll.scrollTo(0, Math.max(0, logView.getHeight() - logScroll.getHeight())));
    }

    private void renderLog() {
        logText.clear();
        JSONArray a = G.log(this);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null) append(o.optString("w"), o.optString("t"));
        }
        scrollDown();
    }

    private void append(String who, String text) {
        if (logText.length() > 0) logText.append("\n\n");
        int s = logText.length();
        logText.append(who).append(": ");
        int color = Core.ME.equals(who) ? ORANGE : CYAN;
        logText.setSpan(new ForegroundColorSpan(color), s, logText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        logText.setSpan(new StyleSpan(Typeface.BOLD), s, logText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        logText.append(text);
        logView.setText(logText);
    }

    // ------------------------------------------------------------------
    // Pencereler
    private boolean waAllowed() {
        String s = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(getPackageName());
    }

    private void showNotes() {
        JSONArray n = G.notes(this);
        if (n.length() == 0) { new AlertDialog.Builder(this).setTitle("Notlar").setMessage("Hiç not yok reis.\n\n\"Gardaş not al ...\" de, yazayım.").setPositiveButton("Tamam", null).show(); return; }
        String[] items = new String[n.length()];
        for (int i = 0; i < n.length(); i++) {
            JSONObject o = n.optJSONObject(i);
            String d = o == null ? "" : new java.text.SimpleDateFormat("d MMM HH:mm", G.TR).format(new java.util.Date(o.optLong("d")));
            items[i] = "• " + (o == null ? "" : o.optString("t")) + "   (" + d + ")";
        }
        new AlertDialog.Builder(this).setTitle("Notlar (silmek için dokun)")
                .setItems(items, (d, which) -> new AlertDialog.Builder(this).setMessage("Bu not silinsin mi?\n\n" + items[which])
                        .setPositiveButton("Sil", (d2, w2) -> { G.removeNote(this, which); showNotes(); })
                        .setNegativeButton("Vazgeç", null).show())
                .setNegativeButton("Hepsini sil", (d, w) -> new AlertDialog.Builder(this).setMessage("Bütün notlar silinsin mi?")
                        .setPositiveButton("Sil", (d2, w2) -> G.clearNotes(this)).setNegativeButton("Vazgeç", null).show())
                .setPositiveButton("Kapat", null).show();
    }

    private void showMemory() {
        JSONObject m = Brain.load(this);
        final List<String> labels = new ArrayList<>();
        final List<String[]> refs = new ArrayList<>();
        addMem(m, "facts", "🧠 ", labels, refs);
        addMem(m, "learned", "📚 ", labels, refs);
        addMem(m, "style", "🗣 ", labels, refs);
        String sum = m.optString("summary");
        StringBuilder head = new StringBuilder("🧠 Reis hakkında bildiklerim  📚 Öğrendiklerim  🗣 Konuşma tarzın");
        if (!sum.isEmpty()) head.append("\n\nÖzet: ").append(sum);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Hafıza (silmek için dokun)");
        if (labels.isEmpty()) b.setMessage(head + "\n\nHafıza şimdilik boş reis. Konuştukça doluyor; \"gardaş bunu unutma ...\" diyerek de yazdırabilirsin.");
        else b.setItems(labels.toArray(new String[0]), (d, which) -> {
            String[] ref = refs.get(which);
            new AlertDialog.Builder(this).setMessage("Hafızadan silinsin mi?\n\n" + labels.get(which))
                    .setPositiveButton("Sil", (d2, w2) -> { Brain.remove(this, ref[0], Integer.parseInt(ref[1])); showMemory(); })
                    .setNegativeButton("Vazgeç", null).show();
        });
        b.setNeutralButton("Bilgi", (d, w) -> new AlertDialog.Builder(this).setMessage(head.toString()).setPositiveButton("Tamam", null).show());
        b.setNegativeButton("Sıfırla", (d, w) -> new AlertDialog.Builder(this).setMessage("Bütün hafıza ve sohbet kaydı silinsin mi? Notlar kalır.")
                .setPositiveButton("Sil", (d2, w2) -> { Brain.wipe(this); G.clearLog(this); renderLog(); })
                .setNegativeButton("Vazgeç", null).show());
        b.setPositiveButton("Kapat", null).show();
    }

    private static void addMem(JSONObject m, String key, String icon, List<String> labels, List<String[]> refs) {
        JSONArray a = m.optJSONArray(key);
        if (a == null) return;
        for (int i = 0; i < a.length(); i++) {
            labels.add(icon + a.optString(i));
            refs.add(new String[]{key, String.valueOf(i)});
        }
    }

    private void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), dp(4));

        TextView kt = new TextView(this);
        kt.setText("Gemini anahtarı (ücretsiz): aistudio.google.com/apikey adresinden Google hesabınla \"Create API key\" de, buraya yapıştır.");
        box.addView(kt);
        EditText key = new EditText(this);
        key.setSingleLine(true);
        key.setHint("AIza...");
        key.setText(G.key(this));
        box.addView(key);
        Button getKey = new Button(this);
        getKey.setText("Anahtar almaya git");
        getKey.setAllCaps(false);
        getKey.setOnClickListener(v -> open("https://aistudio.google.com/apikey"));
        box.addView(getKey);

        CheckBox ann = check("WhatsApp mesajı gelince sesli haber ver", "announce", true);
        CheckBox rc = check("Mesajın içeriğini de sesli oku", "read_content", true);
        CheckBox vt = check("Yazdığımda da sesli cevap ver", "voice_typed", true);
        box.addView(ann);
        box.addView(rc);
        box.addView(vt);

        TextView vh = new TextView(this);
        vh.setText("\nSES (ücretsiz)\nGemini sesi Ankara ağzıyla, sıcak ve samimi konuşur; aynı anahtarla çalışır. Ücretsiz kota biterse ya da uzun okumalarda telefonun Türkçe sesine geçer.");
        box.addView(vh);
        CheckBox gv = check("Sıcak Gemini sesini kullan (Ankara ağzı)", "gemini_voice", true);
        box.addView(gv);
        final String[] gvNames = new String[GeminiVoice.VOICES.length];
        String[] gvLabels = new String[GeminiVoice.VOICES.length];
        int gvSel = 0;
        for (int i = 0; i < gvNames.length; i++) {
            gvNames[i] = GeminiVoice.VOICES[i][0];
            gvLabels[i] = GeminiVoice.VOICES[i][0] + " — " + GeminiVoice.VOICES[i][1];
            if (gvNames[i].equals(GeminiVoice.voice(this))) gvSel = i;
        }
        android.widget.Spinner gsp = new android.widget.Spinner(this);
        gsp.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, gvLabels));
        gsp.setSelection(gvSel);
        box.addView(gsp);
        TextView sth = new TextView(this);
        sth.setText("Konuşma tarzı (boş bırakırsan Ankara ağzı, sıcak abi):");
        box.addView(sth);
        EditText style = new EditText(this);
        style.setHint(GeminiVoice.DEFAULT_STYLE);
        style.setText(G.p(this).getString("voice_style", ""));
        box.addView(style);

        final List<String> pv = Speaker.get(this).phoneVoices();
        TextView pvt = new TextView(this);
        pvt.setText("Telefon sesi (yedek):");
        box.addView(pvt);
        List<String> pvLabels = new ArrayList<>();
        pvLabels.add("Varsayılan");
        int pvSel = 0;
        String curPv = G.p(this).getString("phone_voice", "");
        for (int i = 0; i < pv.size(); i++) {
            pvLabels.add("Ses " + (i + 1) + (pv.get(i).contains("network") ? " (internet)" : "") + "  " + pv.get(i));
            if (pv.get(i).equals(curPv)) pvSel = i + 1;
        }
        android.widget.Spinner psp = new android.widget.Spinner(this);
        psp.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, pvLabels));
        psp.setSelection(pvSel);
        box.addView(psp);

        TextView rt = new TextView(this);
        rt.setText("Konuşma hızı");
        rt.setPadding(0, dp(10), 0, 0);
        box.addView(rt);
        SeekBar rate = new SeekBar(this);
        rate.setMax(100);
        rate.setProgress((int) ((G.p(this).getFloat("rate", 0.95f) - 0.5f) * 100));
        box.addView(rate);
        TextView pt = new TextView(this);
        pt.setText("Ses tonu (kalın ↔ ince)");
        box.addView(pt);
        SeekBar pitch = new SeekBar(this);
        pitch.setMax(100);
        pitch.setProgress((int) ((G.p(this).getFloat("pitch", 0.88f) - 0.5f) * 100));
        box.addView(pitch);

        Button wa = new Button(this);
        wa.setAllCaps(false);
        wa.setText(waAllowed() ? "WhatsApp izni verildi ✓" : "WhatsApp iznini ver (Gardaş'ı aç)");
        wa.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        box.addView(wa);
        Button tts = new Button(this);
        tts.setAllCaps(false);
        tts.setText("Türkçe ses ayarları / ses indir");
        tts.setOnClickListener(v -> {
            try { startActivity(new Intent("com.android.settings.TTS_SETTINGS")); }
            catch (Exception e) { Toast.makeText(this, "Ayarlar > Erişilebilirlik > Metin okuma", Toast.LENGTH_LONG).show(); }
        });
        box.addView(tts);
        Button bat = new Button(this);
        bat.setAllCaps(false);
        bat.setText("Pil kısıtlamasını kaldır (arka planda kapanmasın)");
        bat.setOnClickListener(v -> {
            try { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); }
            catch (Exception ignored) { }
        });
        box.addView(bat);

        TextView help = new TextView(this);
        help.setPadding(0, dp(12), 0, 0);
        help.setText("KOMUTLAR\n"
                + "• Gardaş aktif ol / Gardaş devre dışı ol\n"
                + "• Gardaş not al yarın inverteri kontrol et\n"
                + "• Gardaş notlarımı oku / son notu sil / notları sil\n"
                + "• Gardaş mesajları oku\n"
                + "• Gardaş cevap yaz akşam uğrarım  (sonra: evet)\n"
                + "• Gardaş Ahmet'e cevap yaz tamamdır\n"
                + "• Gardaş WhatsApp'tan Ali'ye yaz geliyorum\n"
                + "• Gardaş hata kodu 04 ne demek / uyarı 15\n"
                + "• Gardaş kışın panel verimi ne olur\n"
                + "• Gardaş bunu unutma: ...\n"
                + "• Gardaş araştır ...\n"
                + "• PDF tuşu: dosya seç → oku / analiz et / soru sor\n"
                + "• Gardaş belgeyi oku / belgeyi analiz et / belgede teslim tarihi ne\n"
                + "• Okurken durdurmak: yüze ya da Sus tuşuna dokun\n"
                + "Gardaş konuştuktan sonra 12 saniye boyunca \"gardaş\" demeden de cevap verebilirsin.");
        box.addView(help);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this).setTitle("Ayarlar").setView(sv)
                .setPositiveButton("Kaydet", (d, w) -> {
                    G.p(this).edit()
                            .putString("gemini_key", key.getText().toString().trim())
                            .putBoolean("announce", ann.isChecked())
                            .putBoolean("read_content", rc.isChecked())
                            .putBoolean("voice_typed", vt.isChecked())
                            .putFloat("rate", 0.5f + rate.getProgress() / 100f)
                            .putFloat("pitch", 0.5f + pitch.getProgress() / 100f)
                            .putBoolean("gemini_voice", gv.isChecked())
                            .putString("gemini_voice_name", gvNames[Math.max(0, gsp.getSelectedItemPosition())])
                            .putString("voice_style", style.getText().toString().trim())
                            .putString("phone_voice", psp.getSelectedItemPosition() <= 0 ? "" : pv.get(psp.getSelectedItemPosition() - 1))
                            .apply();
                    Speaker.get(this).stop();
                    Core.get(this).say("Selam reis, napıyon? Ayarları kaydettim gari. Sesim nasıl, beğendin mi?");
                })
                .setNegativeButton("Vazgeç", null).show();
    }

    private CheckBox check(String text, String key, boolean def) {
        CheckBox c = new CheckBox(this);
        c.setText(text);
        c.setChecked(G.p(this).getBoolean(key, def));
        return c;
    }

    private void open(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) { }
    }
}
