package com.ortagim.app;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ortağım'ın komut beyni. Ekrandan bağımsız çalışır: hem arka plandaki dinleme servisi
 * hem de ekran buraya söylenenleri iletir.
 */
public class Assistant {
    public interface Ui {
        void onLog(String line);
        void onStatus(String s);
    }

    private static Assistant inst;

    public static synchronized Assistant get(Context c) {
        if (inst == null) inst = new Assistant(c.getApplicationContext());
        return inst;
    }

    private static final int U = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern WAKE = Pattern.compile("\\b(hey\\s+|hadi\\s+)?(ortağım|ortağı|ortağ|ortak|ortaam|ortağum)\\b", U);
    private static final String YES = "\\b(evet|gönder|tamam|olur|he|aynen|at|yolla|ara|tabii|tabi|gönderebilirsin)\\b";
    private static final String NO = "\\b(hayır|iptal|vazgeç|dur|yok|istemem|boşver|gönderme|arama)\\b";

    private static final int IDLE = 0, WAIT_REPLY_TEXT = 1, WAIT_SEND_OK = 2, WAIT_REM_TIME = 3, WAIT_CALL_OK = 4,
            WAIT_WA_TEXT = 5, WAIT_WA_SEND = 6;

    private final Context ctx;
    private final Speaker speaker;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService brainExec = Executors.newSingleThreadExecutor();
    private final StringBuilder logBuf = new StringBuilder();
    private Ui ui;

    private int state = IDLE;
    private boolean chatMode = false;
    private long awakeUntil = 0;
    private boolean followAfter = false;
    private Store.Msg pendingTarget;
    private String pendingText, pendingCallNumber, pendingRemText, pendingWaNumber, pendingWaName;
    private String pendingLook;
    private static final String LOOK = "(şuna|buna|şuraya|buraya|ekrana|panoya|tabelaya|kameraya|bu yazıya|şu yazıya) bak|bakar mısın|bakıver|ne görüyorsun|görüyor musun|"
            + "\\bbu ne(dir)?\\b|\\bşu ne(dir)?\\b|kamerayla|(şunu|bunu|şurayı|burayı|yazıyı|ekranı) oku|ne yazıyor|kapı numara";

    private Assistant(Context c) {
        ctx = c;
        speaker = Speaker.get(c);
        speaker.addListener(on -> {
            if (!on) {
                awakeUntil = System.currentTimeMillis() + (followAfter || chatMode || state != IDLE ? 15000 : 6000);
                followAfter = false;
            }
        });
    }

    // ---------- Ekran bağlantısı ----------

    public void setUi(Ui u) { ui = u; }
    public String logText() { return logBuf.toString(); }
    public boolean isChat() { return chatMode; }

    public boolean isAwake() {
        return state != IDLE || chatMode || System.currentTimeMillis() < awakeUntil || speaker.isSpeaking();
    }

    private void log(String s) {
        logBuf.append("\n").append(s).append("\n");
        if (logBuf.length() > 6000) logBuf.delete(0, logBuf.length() - 4000);
        main.post(() -> { if (ui != null) ui.onLog(s); });
    }

    private void status(String s) { main.post(() -> { if (ui != null) ui.onStatus(s); }); }

    private void reply(String text, boolean expectAnswer) {
        log("Ortağım: " + text);
        followAfter = expectAnswer;
        awakeUntil = System.currentTimeMillis() + 60000; // konuşma bitince yeniden ayarlanır
        speaker.say(text);
    }

    /** Mesaj haberi gibi Ortağım'ın kendiliğinden söyledikleri; ardından "oku" demeye fırsat verir. */
    public void announce(String text) {
        followAfter = true;
        speaker.say(text);
    }

    /** Yüze dokunulunca ya da asistan tuşuna basılınca. */
    public void wake() {
        String[] hi = {"Buyur gardaşım?", "Söyle ortağım.", "He gardaş, dinliyorum."};
        reply(hi[(int) (Math.random() * hi.length)], true);
    }

    // ---------- Duyulan cümle ----------

    /** @return dikkate alındıysa true (uyanma kelimesi yoksa ve uyanık değilse yok sayılır). */
    public boolean onHeard(String raw, boolean voice) {
        if (raw == null || raw.trim().isEmpty()) return false;
        String s = raw.toLowerCase(Store.TR).trim();
        Matcher w = WAKE.matcher(s);
        boolean hasWake = w.find();
        if (voice && !hasWake && !isAwake()) return false;

        String cmd = raw.trim();
        if (hasWake) {
            String src = raw.length() == s.length() ? raw.trim() : s;
            Matcher w2 = WAKE.matcher(src.toLowerCase(Store.TR));
            if (w2.find()) cmd = (src.substring(0, w2.start()) + " " + src.substring(w2.end()));
            cmd = cmd.replaceAll("^[\\s,.!?]+", "").replaceAll("\\s+", " ").trim();
        }
        log("Sen: " + raw);
        if (hasWake && cmd.isEmpty()) {
            if (speaker.isSpeaking()) speaker.stop();
            wake();
            return true;
        }
        try { process(cmd); }
        catch (Exception e) { reply("Bir şeyler ters gitti gardaş, bir daha söyler misin?", true); }
        return true;
    }

    public void command(String cmd) {
        if ("bak".equals(cmd)) doLook();
        else if ("oku".equals(cmd)) doRead();
        else if ("cevapla".equals(cmd)) startReply("", null);
        else if ("sohbet".equals(cmd)) startChat();
    }

    private static boolean has(String s, String regex) { return Pattern.compile(regex, U).matcher(s).find(); }

    private void process(String raw) {
        String s = raw.toLowerCase(Store.TR).trim();

        if (has(s, "^(sus|dur|kes|tamam sus|yeter|sessiz ol)\\b")) {
            speaker.stop();
            state = IDLE;
            awakeUntil = 0;
            return;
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
                askSend(pendingTarget, raw);
                return;
            case WAIT_CALL_OK:
                state = IDLE;
                if (has(s, YES) && !has(s, NO)) callNow(pendingCallNumber);
                else reply("Tamam, aramıyorum.", false);
                return;
            case WAIT_REM_TIME:
                state = IDLE;
                Reminders.Parsed t = Reminders.parse(raw);
                if (t.when < 0) { reply("Zamanı çıkaramadım gardaş. Mesela \"yarım saat sonra\" ya da \"saat 5'te\" de.", false); return; }
                setReminder(t.when, pendingRemText);
                return;
            case WAIT_WA_TEXT:
                state = IDLE;
                if (has(s, "^(iptal|vazgeç|boşver)")) { reply("Tamam, vazgeçtik.", false); return; }
                openWhatsApp(pendingWaNumber, pendingWaName, raw);
                return;
            case WAIT_WA_SEND:
                state = IDLE;
                if (has(s, NO)) { reply("Tamam, göndermedim. Yazı WhatsApp'ta duruyor.", false); return; }
                if (has(s, YES)) { pressWhatsAppSend(); return; }
                openWhatsApp(pendingWaNumber, pendingWaName, raw);
                return;
        }

        if (chatMode) {
            if (has(s, "^(görüşürüz|kapat|bitti|çıkış|sohbeti (bitir|kapat)|hadi eyvallah|eyvallah)")) {
                chatMode = false;
                reply("Eyvallah gardaşım, görüşürüz. Ne zaman istersen \"Ortağım\" de, buradayım.", false);
                return;
            }
            if (!has(s, "hatırlat|mesajları oku|aklında tut|whats\\s?app|mesaj yaz|cevap yaz|" + LOOK)) { chat(raw); return; }
        }

        if (has(s, LOOK)) {
            look(raw);
            return;
        }
        if (has(s, "aklında tut|unutma ki|bunu unutma|aklına yaz")) {
            String f = raw.replaceAll("(?iu).*?(aklında tut|unutma ki|bunu unutma|aklına yaz)[:,]?", "").trim();
            if (f.isEmpty()) { reply("Neyi aklımda tutayım gardaş?", false); return; }
            Brain.addFact(ctx, f);
            reply("Tamamdır gardaş, aklıma kazıdım.", chatMode);
        } else if (has(s, "hakkımda ne biliyorsun|beni ne kadar tanıyorsun|neler hatırlıyorsun")) {
            JSONArray fa = Brain.load(ctx).optJSONArray("facts");
            if (fa == null || fa.length() == 0) { reply("Daha yeni tanışıyoruz gardaş, anlattıkça öğreneceğim.", false); return; }
            StringBuilder sb = new StringBuilder("Senin hakkında bildiklerimden bazıları: ");
            for (int i = Math.max(0, fa.length() - 6); i < fa.length(); i++) sb.append(fa.optString(i)).append(". ");
            reply(sb.toString(), false);
        } else if (has(s, "hatırlatma(lar)?(ım)?\\s*(neler|ne var|listele|göster|var mı)") || has(s, "^hatırlatmalar")) {
            listReminders();
        } else if (has(s, "hatırlat")) {
            Reminders.Parsed t = Reminders.parse(raw);
            if (t.when < 0) {
                pendingRemText = t.text;
                state = WAIT_REM_TIME;
                reply("Ne zaman hatırlatayım gardaş?", true);
            } else setReminder(t.when, t.text);
        } else if (has(s, "saat kaç")) {
            reply("Saat " + new SimpleDateFormat("HH:mm", Store.TR).format(new Date()) + " gardaşım.", false);
        } else if (has(s, "whats\\s?app") && has(s, "\\b(yaz|mesaj at|mesaj yaz|gönder|de ki)\\b")) {
            whatsappTo(raw);
        } else if (has(s, "\\b(cevap|yanıt|cevapla|yanıtla|yaz|gönder|mesaj at|de ki)\\b") && !has(s, "^(mesajları )?oku")) {
            Matcher m = Pattern.compile("^(.*?)\\b(cevap yaz|cevap ver|cevapla|yanıt ver|yanıtla|mesaj yaz|mesaj at|de ki|yaz|gönder|cevap)\\b(.*)$", U).matcher(s);
            String before = "", text = "";
            if (m.find()) {
                before = m.group(1);
                text = raw.length() == s.length() ? raw.substring(m.start(3)).trim() : m.group(3).trim();
            }
            text = text.replaceAll("(?iu)\\s*diye$", "").replaceAll("^[,:\\s]+", "").trim();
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
            startCall(m.find() ? m.group(1).trim() : "");
        } else if (has(s, "\\baç\\b|açar mısın|açsana")) {
            Matcher m = Pattern.compile("^(.*?)\\s*(uygulamasını\\s+)?\\b(aç|açar mısın|açsana)\\b", U).matcher(s);
            openApp(m.find() ? m.group(1).trim() : "");
        } else if (has(s, "^(merhaba|selam|naber|nasılsın|n'aber)") && !Brain.hasKey(ctx)) {
            reply("Eyvallah gardaşım, iyiyim. Sen nasılsın? Bir işin varsa söyle, hallederiz.", true);
        } else if (Brain.hasKey(ctx)) {
            chat(raw);
        } else {
            reply("Bunu çözemedim gardaş. \"Mesajları oku\", \"cevap yaz\", \"10 dakika sonra hatırlat\" gibi söyle.", false);
        }
    }

    // --- Mesaj okuma ---
    private void doRead() {
        List<Store.Msg> un = Store.unread();
        if (un.isEmpty()) {
            Store.Msg last = Store.last();
            if (last == null) reply("Yeni mesaj yok gardaşım, ortalık sakin.", false);
            else { Store.target = last; reply("Yeni mesaj yok. En son " + last.sender + " yazmıştı: " + last.text, last.reply != null); }
            return;
        }
        StringBuilder sb = new StringBuilder();
        int start = Math.max(0, un.size() - 5);
        if (un.size() > 5) sb.append(un.size()).append(" mesaj var, son beşini okuyorum. ");
        Store.Msg replyable = null;
        String prev = null;
        for (int i = 0; i < un.size(); i++) {
            Store.Msg m = un.get(i);
            m.read = true;
            if (i < start) continue;
            if (!m.sender.equals(prev)) sb.append(m.sender).append(" yazmış: ");
            sb.append(m.text).append(". ");
            prev = m.sender;
            if (m.reply != null) replyable = m;
        }
        if (replyable != null) { Store.target = replyable; sb.append("Cevap vereceksen \"mesaj yaz\" de."); }
        reply(sb.toString(), replyable != null);
    }

    // --- Cevap yazma ---
    private void startReply(String text, Store.Msg target) {
        if (target == null) target = Store.lastReplyable();
        if (target == null) {
            reply("Cevap verebileceğim bir mesaj yok gardaş. Yeni birine yazmak için \"WhatsApp'tan Ahmet'e yaz\" de.", false);
            return;
        }
        if (text == null || text.isEmpty()) {
            pendingTarget = target;
            state = WAIT_REPLY_TEXT;
            reply(target.sender + " için ne yazayım?", true);
        } else askSend(target, text);
    }

    private void askSend(Store.Msg target, String text) {
        pendingTarget = target;
        pendingText = text;
        state = WAIT_SEND_OK;
        reply(target.sender + " için yazdım: " + text + ". Gönder dersen gönderirim.", true);
    }

    private void sendNow() {
        if (pendingTarget != null && Store.sendReply(ctx, pendingTarget, pendingText)) {
            Store.target = pendingTarget;
            reply("Gönderdim gardaşım.", false);
        } else reply("Gönderemedim gardaş. Mesajın bildirimi kapanmış olabilir.", false);
    }

    // --- WhatsApp'tan yeni mesaj ---
    private void whatsappTo(String raw) {
        String s = raw.toLowerCase(Store.TR);
        Matcher m = Pattern.compile("whats\\s?app\\S*\\s+(?:dan\\s+|den\\s+|tan\\s+|ten\\s+)?(.+?)\\s*\\b(mesaj yaz|yaz|mesaj at|gönder|de ki)\\b(.*)$", U).matcher(s);
        if (!m.find()) { reply("Kime yazayım gardaş? Mesela \"WhatsApp'tan Ahmet'e yaz\" de.", false); return; }
        String who = m.group(1).replaceAll("'.*$", "").replaceAll("(ya|ye|a|e)$", "").trim();
        String text = m.group(3).replaceAll("\\s*diye$", "").trim();
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            reply("Rehbere bakma iznim yok gardaş. Uygulamayı açıp izin ver.", false);
            return;
        }
        String[] c = findContact(who);
        if (c == null) { reply(who + " diye birini rehberde bulamadım gardaş.", false); return; }
        String num = c[1].replaceAll("[^0-9+]", "");
        if (num.startsWith("+")) num = num.substring(1);
        else if (num.startsWith("00")) num = num.substring(2);
        else if (num.startsWith("0")) num = "90" + num.substring(1);
        else if (num.length() == 10) num = "90" + num;
        pendingWaNumber = num;
        pendingWaName = c[0];
        if (text.isEmpty()) {
            state = WAIT_WA_TEXT;
            reply(c[0] + " için ne yazayım?", true);
        } else openWhatsApp(num, c[0], text);
    }

    private void openWhatsApp(String num, String name, String text) {
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + num + "?text=" + Uri.encode(text)));
        i.setPackage("com.whatsapp");
        if (!startAct(i)) { i.setPackage(null); if (!startAct(i)) { reply("WhatsApp'ı açamadım gardaş.", false); return; } }
        pendingWaNumber = num;
        pendingWaName = name;
        state = WAIT_WA_SEND;
        reply(name + " için yazdım: " + text + ". Gönder dersen gönderirim.", true);
    }

    private void pressWhatsAppSend() {
        main.postDelayed(() -> {
            if (WaSendService.clickSend()) reply("Gönderdim gardaşım.", false);
            else reply("Gönder tuşuna basamadım gardaş, sen bas. Kendim basabilmem için Ayarlar'dan \"WhatsApp gönder yardımcısı\"nı aç.", false);
        }, 600);
    }

    // --- Hatırlatma ---
    private void setReminder(long when, String text) {
        if (when <= System.currentTimeMillis()) { reply("O saat geçti gardaş, başka zaman söyle.", false); return; }
        Reminders.add(ctx, when, text);
        reply("Tamamdır gardaş. " + Reminders.human(when) + " için kurdum: " + text + ".", false);
    }

    private void listReminders() {
        JSONArray a = Reminders.list(ctx);
        if (a.length() == 0) { reply("Kurulu hatırlatma yok gardaşım.", false); return; }
        StringBuilder sb = new StringBuilder(a.length() + " hatırlatman var. ");
        for (int i = 0; i < a.length() && i < 6; i++) {
            JSONObject o = a.optJSONObject(i);
            sb.append(Reminders.human(o.optLong("when"))).append(", ").append(o.optString("text")).append(". ");
        }
        reply(sb.toString(), false);
    }

    // --- Arama ---
    private void startCall(String who) {
        who = who.replaceAll("'.*$", "").trim();
        if (who.isEmpty()) { reply("Kimi arayayım gardaş?", false); return; }
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            reply("Rehbere bakma iznim yok gardaş. Uygulamayı açıp izin ver.", false);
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
        try (Cursor c = ctx.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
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
        boolean can = ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED;
        if (!startAct(new Intent(can ? Intent.ACTION_CALL : Intent.ACTION_DIAL, u))) reply("Arayamadım gardaş.", false);
    }

    // --- Uygulama açma (banka hariç) ---
    private static final Pattern BANK = Pattern.compile(
            "bank|banka|ziraat|garanti|akbank|yapı ?kredi|yapikredi|işcep|iscep|isbank|qnb|finans|denizbank|halk|vakıf|vakif|enpara|papara|"
            + "kuveyt|albaraka|\\bing\\b|teb|fibabanka|odea|şeker|sekerbank|paycell|ininal|tosla|param|bonus|maximum|cepte|wallet|cüzdan|"
            + "paypal|revolut|wise|binance|btcturk|paribu|kripto|crypto|borsa|yatırım|midas|kredi|ödeme|payment", U);

    static boolean isBank(String pkg, String label) {
        return BANK.matcher(pkg).find() || (label != null && BANK.matcher(label.toLowerCase(Store.TR)).find());
    }

    private void openApp(String name) {
        name = name.replaceAll("'.*$", "").replaceAll("\\b(bana|bir|şu|şunu)\\b", "").trim();
        if (name.isEmpty()) { reply("Neyi açayım gardaş?", false); return; }
        if (isBank("", name)) { reply("Banka ve para uygulamalarına dokunmuyorum gardaş, onları sen aç.", false); return; }
        String n = name.toLowerCase(Store.TR).replace(" ", "");
        PackageManager pm = ctx.getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        String bestPkg = null, bestLabel = null;
        for (ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
            String label = ri.loadLabel(pm).toString();
            if (isBank(ri.activityInfo.packageName, label)) continue;
            String l = label.toLowerCase(Store.TR).replace(" ", "");
            if (l.equals(n)) { bestPkg = ri.activityInfo.packageName; bestLabel = label; break; }
            if (bestPkg == null && (l.startsWith(n) || (n.length() > 3 && l.contains(n)) || (l.length() > 3 && n.startsWith(l)))) {
                bestPkg = ri.activityInfo.packageName;
                bestLabel = label;
            }
        }
        if (bestPkg == null) { reply(name + " diye bir uygulama bulamadım gardaş.", false); return; }
        Intent li = pm.getLaunchIntentForPackage(bestPkg);
        if (li == null || !startAct(li)) { reply("Açamadım gardaş.", false); return; }
        reply(bestLabel + " açılıyor.", false);
    }

    private boolean startAct(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // --- Hafızalı muhabbet ---
    private void startChat() {
        if (!Brain.hasKey(ctx)) { noKey(); return; }
        chatMode = true;
        state = IDLE;
        Brain.newTalk(ctx);
        String[] hi = {"Gel bakalım gardaşım, anlat, ne var ne yok?", "Eee ortağım, napıyon? Dök içini bakalım.",
                "He valla özledim seni gardaş. Anlat bakalım, neler oldu?"};
        reply(hi[(int) (Math.random() * hi.length)], true);
    }

    private void chat(String text) {
        status("Düşünüyor…");
        awakeUntil = System.currentTimeMillis() + 60000;
        brainExec.execute(() -> {
            Brain.Answer a = Brain.ask(ctx, text);
            main.post(() -> {
                status("");
                if (a.error == null) { reply(a.reply, true); return; }
                if ("nokey".equals(a.error)) noKey();
                else if ("ERRKEY".equals(a.error)) reply("Gemini anahtarında sorun var gardaş. Ayarlar'dan bir kontrol et.", false);
                else if (a.error.startsWith("ERR429")) reply("Bugünlük ücretsiz kotayı doldurduk gardaş, biraz sonra yine konuşuruz.", false);
                else if ("net".equals(a.error)) reply("İnternet yok gibi gardaş, bağlanınca konuşuruz.", false);
                else reply("Bir aksilik oldu gardaş, bir daha söyler misin?", true);
            });
        });
    }

    private void noKey() {
        reply("Muhabbet edip seni hatırlayabilmem için ücretsiz bir Gemini anahtarı lazım gardaş. Ayarlar'da nasıl alınacağı yazıyor.", false);
    }

    // --- Kamerayla görme ---
    private void look(String question) {
        if (!Brain.hasKey(ctx)) { noKey(); return; }
        if (ctx.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            reply("Kameraya bakma iznim yok gardaş. Uygulamayı açıp kamera iznini ver.", false);
            return;
        }
        pendingLook = question;
        if (ui == null) {
            Intent i = new Intent(ctx, MainActivity.class).putExtra("cmd", "bak").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            if (!startAct(i)) reply("Ekranı açamadım gardaş, uygulamayı açıp tekrar söyle.", false);
            return;
        }
        doLook();
    }

    private void doLook() {
        final String q = pendingLook == null ? "Ne görüyorsun?" : pendingLook;
        pendingLook = null;
        status("Bakıyorum…");
        log("Ortağım: (kamerayla bakıyor)");
        awakeUntil = System.currentTimeMillis() + 60000;
        CameraShot.take(ctx, jpeg -> {
            if (jpeg == null) { main.post(() -> { status(""); reply("Kamerayı açamadım gardaş, bir daha dene.", false); }); return; }
            brainExec.execute(() -> {
                Brain.Answer a = Brain.ask(ctx, q, jpeg);
                main.post(() -> {
                    status("");
                    if (a.error == null) reply(a.reply, true);
                    else if (a.error.startsWith("ERR429")) reply("Bugünlük ücretsiz kotayı doldurduk gardaş.", false);
                    else reply("Göremedim gardaş, internet ya da anahtar sorunu olabilir.", false);
                });
            });
        });
    }

    // --- Kendiliğinden ilgilenme ---
    private static final String[] CARE = {
            "Gardaşım, bir bardak su iç bakalım. Kuruyup gideceksin, sonra bana kim bakacak?",
            "Ortağım, epeydir başındasın. Kalk bir gerin, omuzlarını aç, sonra devam.",
            "Hadi koçum, bir su molası. Ben içemiyorum, bari sen iç.",
            "Gardaş, gözlerini ekrandan bir dakika ayır, uzağa bak. Sağlık önemli.",
            "Bak ne diyeceğim, bugün kendine iyi davranıyor musun? Bir çay koy, bir nefes al."};

    public void careNudge() {
        if (state != IDLE || chatMode || speaker.isSpeaking()) return;
        announce(CARE[(int) (Math.random() * CARE.length)]);
        log("Ortağım: (ilgilendi)");
    }
}
