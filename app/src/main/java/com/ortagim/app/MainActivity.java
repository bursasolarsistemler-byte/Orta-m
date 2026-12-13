package com.ortagim.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity implements Assistant.Ui {
    private static final int REQ_PERMS = 2;
    private static final int CYAN = Color.parseColor("#7FE7FF");

    private TextView status, log;
    private ScrollView logScroll;
    private LinearLayout setupBox;
    private EditText input;
    private Button listenBtn;
    private FaceView face;
    private Assistant assistant;
    private final Handler h = new Handler(Looper.getMainLooper());
    private Speaker.Listener faceSpk;
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            face.setListening(VoiceService.hearing && assistant.isAwake());
            updateListenUi();
            h.postDelayed(this, 300);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Store.channels(this);
        assistant = Assistant.get(this);
        buildUi();
        faceSpk = on -> face.setSpeaking(on);
        Speaker.get(this).addListener(faceSpk);
        askPermissions();
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        assistant.setUi(this);
        String old = assistant.logText();
        if (!old.isEmpty()) { log.setText(old); scrollDown(); }
        refreshSetup();
        if (Store.prefs(this).getBoolean("always_listen", true) && micOk()) VoiceService.start(this);
        h.removeCallbacks(poll);
        h.post(poll);
    }

    @Override
    protected void onPause() {
        super.onPause();
        assistant.setUi(null);
        h.removeCallbacks(poll);
    }

    @Override
    protected void onDestroy() {
        if (faceSpk != null) Speaker.get(this).removeListener(faceSpk);
        super.onDestroy();
    }

    private void handleIntent(Intent i) {
        if (i == null) return;
        String cmd = i.getStringExtra("cmd");
        i.removeExtra("cmd");
        if (cmd != null && !cmd.isEmpty()) { assistant.command(cmd); return; }
        String act = i.getAction();
        if (Intent.ACTION_ASSIST.equals(act) || Intent.ACTION_VOICE_COMMAND.equals(act)) assistant.wake();
    }

    // ---------- Arayüz ----------

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);

        face = new FaceView(this);
        face.setOnClickListener(v -> {
            Speaker.get(this).stop();
            if (!VoiceService.running && micOk()) {
                Store.prefs(this).edit().putBoolean("always_listen", true).apply();
                VoiceService.start(this);
            }
            assistant.wake();
        });
        root.addView(face, new LinearLayout.LayoutParams(-1, 0, 1.6f));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int p = dp(12);
        body.setPadding(p, 0, p, p);

        status = new TextView(this);
        status.setTextColor(CYAN);
        status.setTypeface(Typeface.MONOSPACE);
        status.setTextSize(14);
        status.setGravity(Gravity.CENTER);
        body.addView(status);

        setupBox = new LinearLayout(this);
        setupBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(setupBox);

        logScroll = new ScrollView(this);
        log = new TextView(this);
        log.setTextColor(Color.parseColor("#D8E6F0"));
        log.setTypeface(Typeface.MONOSPACE);
        log.setTextSize(13);
        log.setText("\"Ortağım\" de, sonra söyle:\n"
                + "• Mesajları oku  • Mesaj yaz … → Gönder\n"
                + "• WhatsApp'tan Ahmet'e yaz … → Gönder\n"
                + "• 10 dakika sonra ilacımı hatırlat\n"
                + "• Instagram'ı aç  • Annemi ara  • Saat kaç\n"
                + "• Şuna bak / Bu ne / Şunu oku (kamera)\n"
                + "• Sohbet edelim (görüşürüz ile biter)\n"
                + "• Aklında tut, …  • Sus\n");
        logScroll.addView(log);
        body.addView(logScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout typeRow = new LinearLayout(this);
        input = new EditText(this);
        input.setHint("Yazarak da söyleyebilirsin…");
        input.setHintTextColor(Color.GRAY);
        input.setTextColor(Color.WHITE);
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setOnEditorActionListener((v, a, e) -> { sendTyped(); return true; });
        typeRow.addView(input, new LinearLayout.LayoutParams(0, -2, 1f));
        Button send = small("Gönder");
        send.setOnClickListener(v -> sendTyped());
        typeRow.addView(send);
        body.addView(typeRow);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        listenBtn = small("");
        listenBtn.setOnClickListener(v -> toggleListen());
        Button remB = small("Hatırlatmalar");
        remB.setOnClickListener(v -> showReminders());
        Button chatB = small("Sohbet");
        chatB.setOnClickListener(v -> { Speaker.get(this).stop(); assistant.command("sohbet"); });
        Button setB = small("Ayarlar");
        setB.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        for (Button bt : new Button[]{listenBtn, remB, chatB, setB}) row.addView(bt, new LinearLayout.LayoutParams(0, -2, 1f));
        body.addView(row);

        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        updateListenUi();
    }

    private Button small(String t) {
        Button b = new Button(this);
        b.setText(t);
        b.setAllCaps(false);
        b.setTextSize(12);
        return b;
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private void updateListenUi() {
        boolean on = VoiceService.running;
        listenBtn.setText(on ? "Dinleme: açık" : "Dinleme: kapalı");
        if (status.getTag() == null) {
            status.setText(!on ? "Dinleme kapalı. Yüze dokun ya da butona bas."
                    : assistant.isChat() ? "Muhabbetteyiz. Bitirmek için \"görüşürüz\" de."
                    : assistant.isAwake() ? "Dinliyorum gardaş…" : "\"Ortağım\" de, hemen cevap vereyim.");
        }
    }

    private void toggleListen() {
        if (VoiceService.running) {
            Store.prefs(this).edit().putBoolean("always_listen", false).apply();
            VoiceService.stop(this);
        } else {
            if (!micOk()) { askPermissions(); return; }
            Store.prefs(this).edit().putBoolean("always_listen", true).apply();
            VoiceService.start(this);
        }
        h.postDelayed(this::updateListenUi, 400);
    }

    private void sendTyped() {
        String t = input.getText().toString().trim();
        if (t.isEmpty()) return;
        input.setText("");
        assistant.onHeard(t, false);
    }

    @Override public void onLog(String line) { log.append("\n" + line + "\n"); scrollDown(); }

    @Override
    public void onStatus(String s) {
        if (s == null || s.isEmpty()) { status.setTag(null); updateListenUi(); }
        else { status.setTag("x"); status.setText(s); }
    }

    private void scrollDown() { logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN)); }

    // ---------- Kurulum uyarıları ----------

    private boolean micOk() { return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED; }

    private void refreshSetup() {
        setupBox.removeAllViews();
        if (!micOk()) addSetup("⚠ Mikrofon izni yok. Bas, izin ver.", v -> askPermissions());
        if (!listenerEnabled()) {
            addSetup("⚠ Mesajları duymam için \"Bildirim erişimi\" lazım. Bas, Ortağım'ı aç. Açılmazsa: Ayarlar > Uygulamalar > Ortağım > ⋮ > \"Kısıtlı ayarlara izin ver\".",
                    v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        }
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm != null && !pm.isIgnoringBatteryOptimizations(getPackageName())) {
            addSetup("⚠ Arka planda kapanmamam için pil kısıtlamasını kaldır. Bas, \"İzin ver\" de.", v -> {
                try { startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))); }
                catch (Exception e) { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
            });
        }
        if (!Settings.canDrawOverlays(this)) {
            addSetup("⚠ Arka plandayken uygulama açabilmem için \"Diğer uygulamaların üzerinde göster\" iznini aç.",
                    v -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        }
    }

    private void addSetup(String text, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.BLACK);
        t.setTextSize(13);
        t.setBackgroundColor(Color.parseColor("#FFD8A8"));
        t.setPadding(dp(8), dp(6), dp(8), dp(6));
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(4);
        setupBox.addView(t, lp);
    }

    private boolean listenerEnabled() {
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return flat != null && flat.contains(getPackageName());
    }

    private void askPermissions() {
        List<String> need = new ArrayList<>();
        need.add(Manifest.permission.RECORD_AUDIO);
        need.add(Manifest.permission.READ_CONTACTS);
        need.add(Manifest.permission.CALL_PHONE);
        need.add(Manifest.permission.CAMERA);
        if (Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS);
        List<String> missing = new ArrayList<>();
        for (String s : need) if (checkSelfPermission(s) != PackageManager.PERMISSION_GRANTED) missing.add(s);
        if (!missing.isEmpty()) requestPermissions(missing.toArray(new String[0]), REQ_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        refreshSetup();
        if (micOk() && Store.prefs(this).getBoolean("always_listen", true)) VoiceService.start(this);
    }

    private void showReminders() {
        JSONArray a = Reminders.list(this);
        if (a.length() == 0) {
            new AlertDialog.Builder(this).setTitle("Hatırlatmalar").setMessage("Kurulu hatırlatma yok.\n\nÖrnek: \"Ortağım, yarım saat sonra çayı hatırlat\"")
                    .setPositiveButton("Tamam", null).show();
            return;
        }
        String[] items = new String[a.length()];
        int[] ids = new int[a.length()];
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            items[i] = Reminders.human(o.optLong("when")) + " — " + o.optString("text");
            ids[i] = o.optInt("id");
        }
        new AlertDialog.Builder(this).setTitle("Silmek için dokun")
                .setItems(items, (d, w) -> Reminders.remove(this, ids[w]))
                .setNegativeButton("Kapat", null).show();
    }
}
