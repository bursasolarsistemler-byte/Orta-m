package com.ortagim.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.text.InputType;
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

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    private static final int REQ_SPEECH = 1, REQ_PERMS = 2;
    private static final int ORANGE = Color.parseColor("#00C853");
    private static final int GREEN = Color.parseColor("#3DFF8A");
    private static final int U = Pattern.UNICODE_CHARACTER_CLASS | Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;

    // Konuşma durumu
    private static final int IDLE = 0, WAIT_REPLY_TEXT = 1, WAIT_SEND_OK = 2, WAIT_REM_TIME = 3, WAIT_CALL_OK = 4;
    private int state = IDLE;
    private Store.Msg pendingTarget;
    private String pendingText, pendingCallNumber, pendingRemText;

    private TextView status, log;
    private ScrollView logScroll;
    private LinearLayout setupBox;
    private EditText input;
    private Speaker speaker;
    private FaceView face;
    private boolean chatMode = false;
    private final java.util.concurrent.ExecutorService brainExec = java.util.concurrent.Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        speaker = Speaker.get(this);
        Store.channels(this);
        buildUi();
        speaker.setListener(on -> face.setSpeaking(on));
        askPermissions();
        handleIntent(getIntent(), b == null);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent, true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshSetup();
    }

    private void handleIntent(Intent i, boolean fresh) {
        if (i == null) return;
        String cmd = i.getStringExtra("cmd");
        i.removeExtra("cmd");
        if ("oku".equals(cmd)) { doRead(); return; }
        if ("cevapla".equals(cmd)) { startReply("", null); return; }
        String act = i.getAction();
        boolean assist = Intent.ACTION_ASSIST.equals(act) || Intent.ACTION_VOICE_COMMAND.equals(act);
        if (assist || (fresh && Intent.ACTION_MAIN.equals(act) && listenerEnabled()
                && Store.prefs(this).getBoolean("auto_listen", true))) {
            listen();
        }
    }

    // ---------- Arayüz ----------

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#121212"));
        int p = dp(16);
        root.setPadding(p, p, p, p);

        root.setBackgroundColor(Color.BLACK);
        face = new FaceView(this);
        face.setOnClickListener(v -> { speaker.stop(); listen(); });
        root.addView(face, new LinearLayout.LayoutParams(-1, 0, 1.3f));

        TextView title = new TextView(this);
        title.setText("O R T A Ğ I M");
        title.setTextColor(GREEN);
        title.setTextSize(20);
        title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        status = new TextView(this);
        status.setTextColor(Color.LTGRAY);
        status.setGravity(Gravity.CENTER);
        status.setTextSize(15);
        status.setText("Mikrofona bas, söyle gardaş.");
        root.addView(status);

        setupBox = new LinearLayout(this);
        setupBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(setupBox);

        logScroll = new ScrollView(this);
        log = new TextView(this);
        log.setTextColor(GREEN);
        log.setTypeface(Typeface.MONOSPACE);
        log.setTextSize(14);
        log.setPadding(0, dp(12), 0, dp(12));
        log.setText("Neler yapabilirim:\n"
                + "• \"Mesajları oku\"\n"
                + "• \"Cevap yaz akşam geliyorum\" / \"Ahmet'e yaz geliyorum\"\n"
                + "• \"10 dakika sonra ilacımı hatırlat\"\n"
                + "• \"Yarın saat 9'da toplantıyı hatırlat\"\n"
                + "• \"Hatırlatmalarım neler\"\n"
                + "• \"WhatsApp'tan Ahmet'e yaz geliyorum\"\n"
                + "• \"Instagram'ı aç\" / \"Annemi ara\"\n"
                + "• \"Saat kaç\" / \"Sus\"\n"
                + "• \"Sohbet edelim\" (hafızalı muhabbet, \"görüşürüz\" ile biter)\n"
                + "• \"Aklında tut, ...\" / \"Hakkımda ne biliyorsun\"\n");
        logScroll.addView(log);
        root.addView(logScroll, new LinearLayout.LayoutParams(-1, 0, 0.8f));

        LinearLayout typeRow = new LinearLayout(this);
        input = new EditText(this);
        input.setHint("Yazarak da söyleyebilirsin…");
        input.setHintTextColor(Color.GRAY);
        input.setTextColor(Color.WHITE);
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setOnEditorActionListener((v, a, e) -> { sendTyped(); return true; });
        typeRow.addView(input, new LinearLayout.LayoutParams(0, -2, 1f));
        Button send = smallButton("Gönder");
        send.setOnClickListener(v -> sendTyped());
        typeRow.addView(send);
        root.addView(typeRow);

        Button mic = new Button(this);
        mic.setText("🎤  KONUŞ");
        mic.setTextSize(20);
        mic.setTextColor(Color.WHITE);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ORANGE);
        bg.setCornerRadius(dp(40));
        mic.setBackground(bg);
        mic.setOnClickListener(v -> { speaker.stop(); listen(); });
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-1, dp(64));
        mp.topMargin = dp(10);
        root.addView(mic, mp);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        row.setPadding(0, dp(8), 0, 0);
        Button readB = smallButton("Mesajlar");
        readB.setOnClickListener(v -> doRead());
        Button remB = smallButton("Hatırlatmalar");
        remB.setOnClickListener(v -> showReminders());
        Button chatB = smallButton("Sohbet");
        chatB.setOnClickListener(v -> { speaker.stop(); startChat(); });
        Button setB = smallButton("Ayarlar");
        setB.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        for (Button bt : new Button[]{readB, remB, chatB, setB}) row.addView(bt, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(row);

        setContentView(root);
    }

    private Button smallButton(String t) {
        Button b = new Button(this);
        b.setText(t);
        b.setAllCaps(false);
        b.setTextSize(13);
        return b;
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private void refreshSetup() {
        setupBox.removeAllViews();
        if (!listenerEnabled()) {
            addSetup("⚠ Mesajları duyabilmem için \"Bildirim erişimi\" izni lazım. Bas, listeden Ortağım'ı aç.\n"
                    + "Açamıyorsan: Ayarlar > Uygulamalar > Ortağım > sağ üst ⋮ > \"Kısıtlı ayarlara izin ver\", sonra tekrar dene.",
                    v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            addSetup("⚠ Mikrofon izni yok. Bas, izin ver.", v -> askPermissions());
        }
    }

    private void addSetup(String text, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.BLACK);
        t.setTextSize(14);
        t.setBackgroundColor(Color.parseColor("#FFD8A8"));
        t.setPadding(dp(10), dp(10), dp(10), dp(10));
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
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
        if (Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS);
        List<String> missing = new ArrayList<>();
        for (String s : need) if (checkSelfPermission(s) != PackageManager.PERMISSION_GRANTED) missing.add(s);
        if (!missing.isEmpty()) requestPermissions(missing.toArray(new String[0]), REQ_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        refreshSetup();
    }

    // ---------- Dinleme / konuşma ----------

    private void listen() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR");
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "tr-TR");
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, promptFor());
        try {
            startActivityForResult(i, REQ_SPEECH);
            face.setListening(true);
            status.setText("Dinliyorum…");
        } catch (ActivityNotFoundException e) {
            status.setText("Telefonda Google ses tanıma yok. Play Store'dan \"Google\" uygulamasını kur ya da yazarak söyle.");
        }
    }

    private String promptFor() {
        switch (state) {
            case WAIT_REPLY_TEXT: return "Ne yazayım gardaş?";
            case WAIT_SEND_OK: return "Göndereyim mi? (evet / hayır)";
            case WAIT_REM_TIME: return "Ne zaman hatırlatayım?";
            case WAIT_CALL_OK: return "Arayayım mı? (evet / hayır)";
            default: return "Söyle gardaşım…";
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_SPEECH) return;
        face.setListening(false);
        if (res != RESULT_OK || data == null) {
            status.setText("Mikrofona bas, söyle gardaş.");
            return;
        }
        ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (r == null || r.isEmpty()) return;
        heard(r.get(0));
    }

    private void sendTyped() {
        String t = input.getText().toString().trim();
        if (t.isEmpty()) return;
        input.setText("");
        heard(t);
    }

    private void heard(String said) {
        logLine("Sen: " + said);
        status.setText("Mikrofona bas, söyle gardaş.");
        try { process(said); }
        catch (Exception e) { reply("Bir şeyler ters gitti gardaş, bir daha söyler misin?", false); }
    }

    private void reply(String text, boolean thenListen) {
        logLine("Ortağım: " + text);
        speaker.say(text, thenListen ? () -> { if (!isFinishing()) listen(); } : null);
    }

    private void logLine(String s) {
        log.append("\n" + s + "\n");
        logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
    }

    // ---------- Komutlar ----------

    private static boolean has(String s, String regex) { return Pattern.compile(regex, U).matcher(s).find(); }

    private static final String YES = "\\b(evet|gönder|tamam|olur|he|hı hı|aynen|at|yolla|ara|tabii|tabi)\\b";
    private static final String NO = "\\b(hayır|iptal|vazgeç|dur|yok|istemem|boşver|gönderme|arama)\\b";

    private void process(String raw) {
        String s = raw.toLowerCase(Store.TR).trim();

        if (has(s, "^(sus|dur|kes|tamam sus|yeter)\\b")) { speaker.stop(); state = IDLE; return; }

        if (chatMode && state == IDLE) {
            if (has(s, "^(görüşürüz|kapat|bitti|çıkış|sohbeti (bitir|kapat)|hadi eyvallah|eyvallah)")) {
                chatMode = false;
                reply("Eyvallah gardaşım, görüşürüz. Ne zaman istersen buradayım.", false);
                return;
            }
            if (!has(s, "hatırlat|mesajları oku|aklında tut|whats\\s?app")) { chat(raw); return; }
        }

        switch (state) {
            case WAIT_REPLY_TEXT:
                state = IDLE;
                if (has(s, "^(iptal|vazgeç|boşver)")) { reply("Tamam, vazgeçtik.", false); return; }
                askSend(pendingTarget, raw);
                return;
            case WAIT_SEND_OK:
                state = IDLE;
                if (has(s, NO)) { reply("Tamam gardaş, göndermedim.", false); return; }
                if (has(s, YES)) { sendNow(); return; }
                askSend(pendingTarget, raw); // yeni metin söyledi say
                return;
            case WAIT_CALL_OK:
                state = IDLE;
                if (has(s, YES) && !has(s, NO)) {
                    callNow(pendingCallNumber);
                } else {
                    reply("Tamam, aramıyorum.", false);
                }
                return;
            case WAIT_REM_TIME:
                state = IDLE;
                Reminders.Parsed t = Reminders.parse(raw);
                if (t.when < 0) { reply("Zamanı çıkaramadım gardaş. Mesela \"yarım saat sonra\" ya da \"saat 5'te\" de.", false); return; }
                setReminder(t.when, pendingRemText);
                return;
        }

        if (has(s, "aklında tut|unutma ki|bunu unutma|aklına yaz")) {
            String f = raw.replaceAll("(?iu).*?(aklında tut|unutma ki|bunu unutma|aklına yaz)[:,]?", "").trim();
            if (f.isEmpty()) { reply("Neyi aklımda tutayım gardaş? Mesela \"aklında tut, kızımın doğum günü 5 Mart\" de.", false); return; }
            Brain.addFact(this, f);
            reply("Tamamdır gardaş, aklıma kazıdım.", chatMode);
            return;
        }
        if (has(s, "hakkımda ne biliyorsun|beni ne kadar tanıyorsun|neler hatırlıyorsun")) {
            org.json.JSONArray fa = Brain.load(this).optJSONArray("facts");
            if (fa == null || fa.length() == 0) { reply("Daha yeni tanışıyoruz gardaş, anlattıkça öğreneceğim.", false); return; }
            StringBuilder sb = new StringBuilder("Senin hakkında bildiklerimden bazıları: ");
            for (int i = Math.max(0, fa.length() - 6); i < fa.length(); i++) sb.append(fa.optString(i)).append(". ");
            reply(sb.toString(), false);
            return;
        }

        if (has(s, "hatırlatma(lar)?(ım)?\\s*(neler|ne var|listele|göster|var mı)") || has(s, "^hatırlatmalar")) {
            listReminders();
        } else if (has(s, "hatırlat")) {
            Reminders.Parsed t = Reminders.parse(raw);
            if (t.when < 0) {
                pendingRemText = t.text;
                state = WAIT_REM_TIME;
                reply("Ne zaman hatırlatayım gardaş?", true);
            } else {
                setReminder(t.when, t.text);
            }
        } else if (has(s, "saat kaç")) {
            reply("Saat " + new SimpleDateFormat("HH:mm", Store.TR).format(new Date()) + " gardaşım.", false);
        } else if (has(s, "whats\\s?app") && has(s, "\\b(yaz|mesaj at|gönder|de ki)\\b")) {
            whatsappTo(raw);
        } else if (has(s, "\\b(cevap|yanıt|cevapla|yanıtla|yaz|gönder|mesaj at|de ki)\\b") && !has(s, "^(mesajları )?oku")) {
            Matcher m = Pattern.compile("^(.*?)\\b(cevap yaz|cevap ver|cevapla|yanıt ver|yanıtla|mesaj at|de ki|yaz|gönder|cevap)\\b(.*)$", U).matcher(s);
            String before = "", text = "";
            if (m.find()) {
                before = m.group(1);
                int st = m.start(3);
                text = raw.length() >= s.length() ? raw.substring(st).trim() : m.group(3).trim();
            }
            text = text.replaceAll("(?i)\\s*diye$", "").replaceAll("^[,:\\s]+", "").trim();
            Store.Msg target = before.trim().isEmpty() ? null : Store.findBySender(before);
            if (target == null && !text.isEmpty()) {
                Store.Msg named = Store.findBySender(text.split("\\s+")[0]);
                if (named != null && text.split("\\s+").length > 1) { target = named; text = text.substring(text.indexOf(' ') + 1).trim(); }
            }
            startReply(text, target);
        } else if (has(s, "\\boku\\b|mesaj(lar)?ı? (var mı|oku)|ne yazmış|ne demiş|kim yazmış")) {
            doRead();
        } else if (has(s, "sohbet|muhabbet|konuşalım|dertleş|laflayalım")) {
            startChat();
        } else if (has(s, "\\bara\\b|arar mısın|aramayı")) {
            Matcher m = Pattern.compile("^(.*?)\\s*\\b(ara|arar mısın)\\b", U).matcher(s);
            String who = m.find() ? m.group(1).trim() : "";
            startCall(who);
        } else if (has(s, "\\baç\\b|açar mısın|açsana")) {
            Matcher m = Pattern.compile("^(.*?)\\s*(uygulamasını\\s+)?\\b(aç|açar mısın|açsana)\\b", U).matcher(s);
            String app = m.find() ? m.group(1).trim() : "";
            openApp(app);
        } else if (has(s, "^(merhaba|selam|naber|nasılsın|n'aber)")) {
            reply("Eyvallah gardaşım, iyiyim. Sen nasılsın? Bir işin varsa söyle, hallederiz.", false);
        } else if (Brain.hasKey(this)) {
            chat(raw);
        } else {
            reply("Bunu çözemedim gardaş. \"Mesajları oku\", \"cevap yaz\", \"10 dakika sonra hatırlat\" gibi söyle. Muhabbet edeceksen \"sohbet edelim\" de.", false);
        }
    }

    // --- Mesaj okuma ---
    private void doRead() {
        List<Store.Msg> un = Store.unread();
        if (un.isEmpty()) {
            Store.Msg last = Store.last();
            if (last == null) {
                reply("Yeni mesaj yok gardaşım, ortalık sakin.", false);
            } else {
                Store.target = last;
                reply("Yeni mesaj yok. En son " + last.sender + " yazmıştı: " + last.text, false);
            }
            return;
        }
        StringBuilder sb = new StringBuilder();
        int start = Math.max(0, un.size() - 5);
        if (un.size() > 5) sb.append(un.size()).append(" mesaj var, son beşini okuyorum. ");
        Store.Msg replyable = null;
        String prevSender = null;
        for (int i = 0; i < un.size(); i++) {
            Store.Msg m = un.get(i);
            m.read = true;
            if (i < start) continue;
            if (!m.sender.equals(prevSender)) sb.append(m.sender).append(" yazmış: ");
            sb.append(m.text).append(". ");
            prevSender = m.sender;
            if (m.reply != null) replyable = m;
        }
        if (replyable != null) {
            Store.target = replyable;
            sb.append("Cevap vereceksen \"cevap yaz\" de.");
        }
        reply(sb.toString(), replyable != null);
    }

    // --- Cevap yazma ---
    private void startReply(String text, Store.Msg target) {
        if (target == null) target = Store.lastReplyable();
        if (target == null) {
            reply("Cevap verebileceğim bir mesaj yok gardaş. Ancak bildirimden cevap verilebilen mesajlara yazabiliyorum.", false);
            return;
        }
        if (text == null || text.isEmpty()) {
            pendingTarget = target;
            state = WAIT_REPLY_TEXT;
            reply(target.sender + " için ne yazayım?", true);
        } else {
            askSend(target, text);
        }
    }

    private void askSend(Store.Msg target, String text) {
        pendingTarget = target;
        pendingText = text;
        state = WAIT_SEND_OK;
        reply(target.sender + " için şunu yazıyorum: " + text + ". Göndereyim mi?", true);
    }

    private void sendNow() {
        if (pendingTarget != null && Store.sendReply(this, pendingTarget, pendingText)) {
            Store.target = pendingTarget;
            reply("Gönderdim gardaşım.", false);
        } else {
            reply("Gönderemedim gardaş. Mesajın bildirimi kapanmış olabilir, uygulamadan bir bak.", false);
        }
    }

    // --- Hatırlatma ---
    private void setReminder(long when, String text) {
        if (when <= System.currentTimeMillis()) { reply("O saat geçti gardaş, başka zaman söyle.", false); return; }
        Reminders.add(this, when, text);
        reply("Tamamdır gardaş. " + Reminders.human(when) + " için kurdum: " + text + ".", false);
    }

    private void listReminders() {
        JSONArray a = Reminders.list(this);
        if (a.length() == 0) { reply("Kurulu hatırlatma yok gardaşım.", false); return; }
        StringBuilder sb = new StringBuilder(a.length() + " hatırlatman var. ");
        for (int i = 0; i < a.length() && i < 6; i++) {
            JSONObject o = a.optJSONObject(i);
            sb.append(Reminders.human(o.optLong("when"))).append(", ").append(o.optString("text")).append(". ");
        }
        reply(sb.toString(), false);
    }

    private void showReminders() {
        JSONArray a = Reminders.list(this);
        if (a.length() == 0) {
            new AlertDialog.Builder(this).setTitle("Hatırlatmalar").setMessage("Kurulu hatırlatma yok.\n\nÖrnek: \"Yarım saat sonra çayı hatırlat\"")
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
                .setItems(items, (d, w) -> {
                    Reminders.remove(this, ids[w]);
                    logLine("Ortağım: Hatırlatmayı sildim.");
                })
                .setNegativeButton("Kapat", null).show();
    }

    // --- Arama ---
    private void startCall(String who) {
        who = who.replaceAll("'.*$", "").trim();
        if (who.isEmpty()) { reply("Kimi arayayım gardaş? Mesela \"annemi ara\" de.", false); return; }
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            reply("Rehbere bakma iznim yok gardaş. İzin verirsen ararım.", false);
            askPermissions();
            return;
        }
        String[] found = findContact(who);
        if (found == null) { reply(who + " diye birini rehberde bulamadım gardaş.", false); return; }
        pendingCallNumber = found[1];
        state = WAIT_CALL_OK;
        reply(found[0] + " aranıyor, tamam mı?", true);
    }

    private String[] findContact(String spoken) {
        String w = spoken.toLowerCase(Store.TR);
        List<String> cands = new ArrayList<>();
        cands.add(w);
        if (w.length() > 4) cands.add(w.substring(0, w.length() - 1));
        if (w.length() > 5) cands.add(w.substring(0, w.length() - 2));
        try (Cursor c = getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER},
                null, null, null)) {
            if (c == null) return null;
            for (String cand : cands) {
                c.moveToPosition(-1);
                while (c.moveToNext()) {
                    String name = c.getString(0);
                    if (name == null) continue;
                    String n = name.toLowerCase(Store.TR);
                    if (n.equals(cand) || n.startsWith(cand) || n.contains(" " + cand)) return new String[]{name, c.getString(1)};
                }
            }
        } catch (Exception ignored) { }
        return null;
    }

    private void callNow(String number) {
        Uri u = Uri.parse("tel:" + Uri.encode(number));
        boolean can = checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED;
        try { startActivity(new Intent(can ? Intent.ACTION_CALL : Intent.ACTION_DIAL, u)); }
        catch (Exception e) { reply("Arayamadım gardaş.", false); }
    }

    // --- Uygulama açma ---
    private void openApp(String name) {
        name = name.replaceAll("'.*$", "").replaceAll("\\b(bana|bir|şu|şunu)\\b", "").trim();
        if (name.isEmpty()) { reply("Neyi açayım gardaş?", false); return; }
        if (isBank("", name)) { reply("Banka ve para uygulamalarına dokunmuyorum gardaş, onları sen aç.", false); return; }
        String n = name.toLowerCase(Store.TR).replace(" ", "");
        PackageManager pm = getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        String bestPkg = null, bestLabel = null;
        for (ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
            String label = ri.loadLabel(pm).toString();
            String l = label.toLowerCase(Store.TR).replace(" ", "");
            if (isBank(ri.activityInfo.packageName, label)) continue;
            if (l.equals(n)) { bestPkg = ri.activityInfo.packageName; bestLabel = label; break; }
            if (bestPkg == null && (l.startsWith(n) || (n.length() > 3 && l.contains(n)) || (l.length() > 3 && n.startsWith(l)))) {
                bestPkg = ri.activityInfo.packageName;
                bestLabel = label;
            }
        }
        if (bestPkg == null) { reply(name + " diye bir uygulama bulamadım gardaş.", false); return; }
        if (isBank(bestPkg, bestLabel)) { reply("Banka ve para uygulamalarına dokunmuyorum gardaş, onları sen aç.", false); return; }
        Intent li = pm.getLaunchIntentForPackage(bestPkg);
        if (li == null) { reply("Açamadım gardaş.", false); return; }
        reply(bestLabel + " açılıyor.", false);
        startActivity(li);
    }

    // --- Banka engeli ---
    private static final Pattern BANK = Pattern.compile(
            "bank|banka|ziraat|garanti|akbank|yapı ?kredi|yapikredi|işcep|iscep|isbank|qnb|finans|denizbank|halk|vakıf|vakif|enpara|papara|"
            + "kuveyt|albaraka|\\bing\\b|teb|fibabanka|odea|şeker|sekerbank|paycell|ininal|tosla|param|bonus|maximum|cepte|wallet|cüzdan|"
            + "paypal|revolut|wise|binance|btcturk|paribu|kripto|crypto|borsa|yatırım|midas|kredi|ödeme|payment", U);

    private static boolean isBank(String pkg, String label) {
        return BANK.matcher(pkg).find() || (label != null && BANK.matcher(label.toLowerCase(Store.TR)).find());
    }

    // --- WhatsApp'tan yeni mesaj ---
    private void whatsappTo(String raw) {
        String s = raw.toLowerCase(Store.TR);
        Matcher m = Pattern.compile("whats\\s?app\\S*\\s+(?:dan\\s+|den\\s+|tan\\s+|ten\\s+)?(.+?)\\s*\\b(yaz|mesaj at|gönder|de ki)\\b(.*)$", U).matcher(s);
        if (!m.find()) { reply("Kime ne yazayım gardaş? Mesela \"WhatsApp'tan Ahmet'e yaz geliyorum\" de.", false); return; }
        String who = m.group(1).replaceAll("'.*$", "").replaceAll("(ya|ye|a|e)$", "").trim();
        String text = m.group(3).replaceAll("\\s*diye$", "").trim();
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            reply("Rehbere bakma iznim yok gardaş.", false); askPermissions(); return;
        }
        String[] c = findContact(who);
        if (c == null) { reply(who + " diye birini rehberde bulamadım gardaş.", false); return; }
        String num = c[1].replaceAll("[^0-9+]", "");
        if (num.startsWith("+")) num = num.substring(1);
        else if (num.startsWith("00")) num = num.substring(2);
        else if (num.startsWith("0")) num = "90" + num.substring(1);
        else if (num.length() == 10) num = "90" + num;
        Uri u = Uri.parse("https://wa.me/" + num + (text.isEmpty() ? "" : "?text=" + Uri.encode(text)));
        Intent i = new Intent(Intent.ACTION_VIEW, u);
        i.setPackage("com.whatsapp");
        try { startActivity(i); }
        catch (Exception e) { i.setPackage(null); try { startActivity(i); } catch (Exception e2) { reply("WhatsApp'ı açamadım gardaş.", false); return; } }
        reply(c[0] + " ile WhatsApp sohbetini açtım" + (text.isEmpty() ? "." : ", mesajı da yazdım. Gönder tuşuna sen bas.") , false);
    }

    // --- Muhabbet (hafızalı beyin) ---
    private void startChat() {
        if (!Brain.hasKey(this)) { noKey(); return; }
        chatMode = true;
        state = IDLE;
        Brain.newTalk(this);
        String[] hi = {"Gel bakalım gardaşım, anlat, ne var ne yok?", "Eee ortağım, napıyon? Dök içini bakalım.",
                "He valla özledim seni gardaş. Anlat bakalım, neler oldu?"};
        reply(hi[(int) (Math.random() * hi.length)], true);
    }

    private void chat(String text) {
        status.setText("Düşünüyor…");
        face.setListening(true);
        brainExec.execute(() -> {
            Brain.Answer a = Brain.ask(this, text);
            runOnUiThread(() -> {
                face.setListening(false);
                status.setText(chatMode ? "Muhabbetteyiz. Bitirmek için \"görüşürüz\" de." : "Mikrofona bas, söyle gardaş.");
                if (a.error == null) { reply(a.reply, chatMode); return; }
                if ("nokey".equals(a.error)) noKey();
                else if ("ERRKEY".equals(a.error)) reply("Gemini anahtarında sorun var gardaş. Ayarlar'dan bir kontrol et.", false);
                else if (a.error.startsWith("ERR429")) reply("Bugünlük ücretsiz kotayı doldurduk gardaş, biraz sonra yine konuşuruz.", false);
                else if ("net".equals(a.error)) reply("İnternet yok gibi gardaş, bağlanınca konuşuruz.", false);
                else reply("Bir aksilik oldu gardaş, bir daha söyler misin?", chatMode);
            });
        });
    }

    private void noKey() {
        reply("Muhabbet edip seni hatırlayabilmem için ücretsiz bir Gemini anahtarı lazım gardaş. Ayarlar'da nasıl alınacağı yazıyor, bir kere eklemen yeter.", false);
        startActivity(new Intent(this, SettingsActivity.class));
    }
}
