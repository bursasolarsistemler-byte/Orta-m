package com.gardas.app;

import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gardaş'ın aklı: duyduğunu ya da yazılanı alır, komut mu sohbet mi karar verir.
 * Arka planda sadece "gardaş" diye seslenince (ya da az önce konuşuyorken) cevap verir.
 */
public class Core {
    public interface Ui {
        void onLog(String who, String text);
        void onState();
    }

    private static Core inst;

    public static synchronized Core get(Context c) {
        if (inst == null) inst = new Core(c.getApplicationContext());
        return inst;
    }

    public static final String ME = "Reis", BOT = "Gardaş";
    private static final long WINDOW_MS = 12000;

    // "gardaş", "gardaşım", tanıyıcının "kardeş" diye yazdığı haller
    static final Pattern WAKE = Pattern.compile("\\b(gardaş|gardas|gardeş|kardaş|kardas|kardeş|kardes)\\w*");

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    public volatile Ui ui;
    public volatile boolean thinking = false;
    private volatile long windowUntil = 0;

    // bekleyen işler
    private G.Msg replyTarget;      // cevap yazılacak mesaj
    private String replyText;        // onay bekleyen cevap
    private boolean waitDictation;   // "ne yazayım reis?" dedi
    private G.Msg offered;           // "cevap yazayım mı?" diye sordu
    private boolean waitNote;        // "ne not alayım?" dedi
    private boolean docOffer;        // "okuyayım mı, analiz mi edeyim?" diye sordu

    private Core(Context c) {
        ctx = c;
        Speaker.get(c).addListener(on -> {
            if (!on) windowUntil = System.currentTimeMillis() + WINDOW_MS;
            state();
        });
    }

    public boolean windowOpen() { return System.currentTimeMillis() < windowUntil; }

    private void state() {
        Ui u = ui;
        if (u != null) main.post(u::onState);
    }

    private void log(String who, String text) {
        G.addLog(ctx, who, text);
        Ui u = ui;
        if (u != null) main.post(() -> u.onLog(who, text));
    }

    /** Gardaş konuşur: ekrana yazar ve sesli söyler. */
    public void say(String text) { say(text, true); }

    public void say(String text, boolean voice) {
        log(BOT, text);
        if (voice) Speaker.get(ctx).say(text);
        else windowUntil = System.currentTimeMillis() + WINDOW_MS;
    }

    // ------------------------------------------------------------------
    // Girişler
    // ------------------------------------------------------------------

    /** Arka plandaki dinleyiciden gelen sonuçlar. */
    public void heard(List<String> results) {
        if (results == null || results.isEmpty()) return;
        String pick = results.get(0);
        for (String r : results) {
            if (r == null) continue;
            String l = r.toLowerCase(G.TR);
            if (WAKE.matcher(l).find() || l.contains("devre dışı") || l.contains("aktif")) { pick = r; break; }
        }
        handle(pick, false);
    }

    /** Yazarak ya da uygulamadaki mikrofon tuşuyla gelen istek: her zaman Gardaş'a söylenmiş sayılır. */
    public void typed(String text, boolean speakBack) {
        handle(text, true, speakBack);
    }

    private void handle(String raw, boolean direct) { handle(raw, direct, true); }

    private void handle(String raw, boolean direct, boolean voice) {
        if (raw == null) return;
        raw = raw.trim();
        if (raw.isEmpty()) return;
        String low = raw.toLowerCase(G.TR);
        boolean wake = WAKE.matcher(low).find();
        boolean active = G.active(ctx);
        boolean addressed = direct || wake || windowOpen() || replyText != null || waitDictation || waitNote;

        // ---- Devre dışı / aktif komutları ----
        int words = stripWake(raw).split("\\s+").length;
        if (isDeactivate(low) && active && addressed && words <= 4) {
            log(ME, raw);
            clearPending();
            G.setActive(ctx, false);
            windowUntil = 0;
            say("Tamam reis, devre dışı kaldım gari. Lazım olunca gardaş aktif ol de, ya da tuşa bas.", voice);
            state();
            return;
        }
        if (isActivate(low, wake) && (!active || (addressed && words <= 3))) {
            log(ME, raw);
            G.setActive(ctx, true);
            say("Emret reis, aktif oldum. Buradayım he, napıyon?", voice);
            state();
            return;
        }

        if (!active && !direct) return;      // devre dışıyken hiçbir şeye karışmaz
        if (!addressed) return;              // seslenilmediyse arka planda sessiz kalır

        log(ME, raw);
        String cmd = stripWake(raw);
        Brain.addStyle(ctx, cmd);
        route(cmd, voice);
    }

    private static boolean isDeactivate(String l) {
        return l.contains("devre dışı") || l.contains("devre dişi") || l.contains("devredışı") || l.contains("devre disi")
                || l.contains("kendini kapat");
    }

    private static boolean isActivate(String l, boolean wake) {
        boolean phrase = l.contains("aktif ol") || l.contains("aktif et") || l.contains("aktifleş") || l.contains("kendini aç");
        return phrase || (wake && (l.contains("uyan") || l.endsWith(" geri gel")));
    }

    private static String stripWake(String raw) {
        String low = raw.toLowerCase(G.TR);
        Matcher m = WAKE.matcher(low);
        if (!m.find()) return raw.trim();
        // tr küçük harf uzunluğu korur; indeksler uyumlu
        if (low.length() != raw.length()) return WAKE.matcher(low).replaceFirst(" ").trim();
        String s = (raw.substring(0, m.start()) + " " + raw.substring(m.end())).trim();
        return s.replaceAll("^[,.!?\\s]+", "").trim();
    }

    private void clearPending() {
        replyTarget = null; replyText = null; waitDictation = false; offered = null; waitNote = false; docOffer = false;
    }

    // ------------------------------------------------------------------
    // Komut yönlendirme
    // ------------------------------------------------------------------
    private void route(String cmd, boolean voice) {
        String c = cmd.toLowerCase(G.TR).trim();

        // 1) Onay bekleyen WhatsApp cevabı
        if (replyText != null) {
            if (yes(c)) { sendReply(voice); return; }
            if (no(c)) { replyText = null; replyTarget = null; say("Tamam reis, göndermedim.", voice); return; }
            if (startsAny(c, "değiştir", "şöyle yaz", "onun yerine")) {
                replyText = null; waitDictation = true; say("Peki reis, ne yazayım?", voice); return;
            }
            say("Reis, göndereyim mi? Evet ya da hayır de.", voice);
            return;
        }
        // 2) "Ne yazayım reis?" sonrası söylenen metin
        if (waitDictation) {
            waitDictation = false;
            if (no(c)) { replyTarget = null; say("Vazgeçtik reis.", voice); return; }
            askConfirm(cmd, voice);
            return;
        }
        // 3) "Ne not alayım?" sonrası
        if (waitNote) {
            waitNote = false;
            if (no(c)) { say("Peki reis.", voice); return; }
            G.addNote(ctx, cmd);
            say("Not aldım reis, tamamdır.", voice);
            return;
        }
        // 4) "Cevap yazayım mı?" teklifine cevap
        if (offered != null) {
            G.Msg o = offered;
            offered = null;
            if (startsAny(c, "yaz ", "de ki ", "şunu yaz ", "cevap yaz ", "söyle ")) {
                replyTarget = o;
                askConfirm(cmd.replaceFirst("(?i)^(şunu yaz|cevap yaz|yaz|de ki|söyle)\\s*", ""), voice);
                return;
            }
            if (yes(c)) { replyTarget = o; waitDictation = true; say("Söyle reis, ne yazayım?", voice); return; }
            if (no(c)) { say("Tamam reis.", voice); return; }
        }

        if (c.isEmpty()) { say("Buyur reis, dinliyom seni.", voice); return; }

        if (c.equals("sus") || c.equals("dur") || c.startsWith("sus ") || c.contains("okumayı bırak") || c.contains("sesini kes")) {
            Speaker.get(ctx).stop();
            return;
        }

        // ---- Notlar ----
        int ni = indexAny(c, "not al", "not et", "not tut", "not yaz", "şunu not", "kaydet şunu", "bunu kaydet");
        if (ni >= 0) {
            String rest = cmd.substring(Math.min(cmd.length(), ni + keyLen(c, ni))).replaceAll("^[:,\\s]+", "").trim();
            rest = rest.replaceAll("(?i)^(al|et|tut|yaz)\\b", "").trim();
            if (rest.isEmpty()) { waitNote = true; say("Söyle reis, ne not alayım?", voice); return; }
            G.addNote(ctx, rest);
            say("Not aldım reis: " + rest, voice);
            return;
        }

        if (c.contains("not") && (c.contains("oku") || c.contains("neler") || c.contains("söyle") || c.contains("göster")) && !c.contains("not al")) {
            readNotes(voice); return;
        }
        if (c.contains("not") && c.contains("sil")) {
            if (c.contains("son")) {
                JSONArray n = G.notes(ctx);
                if (n.length() == 0) { say("Silecek not yok reis.", voice); return; }
                G.removeNote(ctx, n.length() - 1);
                say("Son notu sildim reis.", voice);
            } else {
                G.clearNotes(ctx);
                say("Bütün notları sildim reis.", voice);
            }
            return;
        }
        // ---- Hafıza ----
        if (c.endsWith("unutma") || c.contains("bunu unutma") || c.contains("şunu unutma") || c.contains("aklında tut")
                || c.contains("hafızana") || c.startsWith("hatırla ")) {
            String fact = cmd.replaceAll("(?i)(bunu|şunu)?\\s*(unutma|aklında tut|hafızana (al|yaz|kaydet))\\s*", " ").replaceAll("^(?i)hatırla\\s+", "").trim();
            if (fact.length() < 3) fact = cmd;
            Brain.addFact(ctx, fact);
            say("Tamam reis, hafızama yazdım, unutmam.", voice);
            return;
        }

        // ---- PDF belge ----
        if (Brain.hasDoc(ctx)) {
            if (c.startsWith("belge: ")) { docOffer = false; doc(Brain.DOC_ASK, cmd.substring(7).trim(), voice); return; }
            boolean docWord = c.contains("pdf") || c.contains("belge") || c.contains("dosya") || c.contains("evrak")
                    || c.contains("sözleşme") || c.contains("fatura") || c.contains("sayfa") || c.contains("rapor") || c.contains("teklif");
            if (docWord && (c.contains("kapat") || c.contains("unut") || c.contains("kaldır"))) {
                docOffer = false;
                Brain.clearDoc(ctx);
                say("Tamam reis, belgeyi kaldırdım.", voice);
                return;
            }
            if (docOffer || docWord) {
                boolean offer = docOffer;
                docOffer = false;
                if (c.contains("analiz") || c.contains("özet") || c.contains("incele") || (offer && yes(c))) { doc(Brain.DOC_ANALYZE, null, voice); return; }
                if ((c.contains("oku") && !c.contains("mesaj")) || c.contains("baştan")) { doc(Brain.DOC_READ, null, voice); return; }
                if (offer && no(c)) { say("Peki reis, lazım olunca belgeden ne istersen sor.", voice); return; }
                if (docWord || offer) { doc(Brain.DOC_ASK, cmd, voice); return; }
            }
        }

        // ---- WhatsApp ----
        if ((c.contains("mesaj") && (c.contains("oku") || c.contains("kim") || c.contains("var mı") || c.contains("neler")))
                || c.equals("oku") || c.equals("okusana")) {
            readMessages(voice); return;
        }
        int ri = indexAny(c, "cevap yaz", "cevap ver", "cevap gönder", "cevap at", "yanıt yaz", "yanıt ver", "geri yaz", "cevabı yaz");
        if (ri >= 0) {
            String name = c.substring(0, ri).replaceAll("\\b(whatsapp|vatsap|tan|dan|'tan|'dan)\\b", " ").trim();
            name = name.replaceAll("['’]?(ye|ya|e|a|ne|na)$", "").trim();
            String text = cmd.substring(Math.min(cmd.length(), ri + keyLen(c, ri))).replaceAll("^[:,\\s]+", "").trim();
            G.Msg target = name.isEmpty() ? G.lastMsg() : G.findSender(name);
            if (target == null) target = G.lastMsg();
            if (target == null) { say("Reis, cevap yazacağım bir WhatsApp mesajı yok. Önce biri yazsın, ben haber veririm.", voice); return; }
            replyTarget = target;
            if (text.isEmpty()) { waitDictation = true; say(target.sender + " için ne yazayım reis?", voice); return; }
            askConfirm(text, voice);
            return;
        }
        if ((c.contains("whatsapp") || c.contains("vatsap")) && (c.contains("yaz") || c.contains("gönder") || c.contains("at"))) {
            whatsappNew(cmd, c, voice); return;
        }

        // ---- Saat / tarih ----
        if (c.contains("saat kaç")) {
            say("Saat " + new SimpleDateFormat("HH:mm", G.TR).format(new Date()) + " reis.", voice); return;
        }
        if (c.contains("bugün günlerden") || c.contains("tarih ne") || c.contains("ayın kaçı")) {
            say("Bugün " + new SimpleDateFormat("d MMMM yyyy, EEEE", G.TR).format(new Date()) + " reis.", voice); return;
        }

        // ---- Güneş paneli / inverter hata kodları (internetsiz) ----
        String kb = SolarKB.lookup(c);
        if (kb != null) { say(kb, voice); return; }

        // ---- Beyin ----
        boolean research = c.contains("araştır") || c.contains("internet") || c.contains("güncel") || c.contains("haber")
                || c.contains("fiyat") || c.contains("kaç lira") || c.contains("dolar") || c.contains("euro")
                || c.contains("hava durumu") || c.contains(" maç") || SolarKB.isSolar(c);
        think(cmd, research, voice);
    }

    private void think(String cmd, boolean research, boolean voice) {
        thinking = true;
        state();
        bg.execute(() -> {
            Brain.Answer a = Brain.ask(ctx, cmd, research);
            main.post(() -> {
                thinking = false;
                if (a.reply != null) say(a.reply, voice);
                else say(errorText(a.error), voice);
                state();
            });
        });
    }

    /** MainActivity PDF yükleyince çağırır. */
    public void pdfLoaded(String name) {
        clearPending();
        docOffer = true;
        say("Reis, " + name + " dosyasını aldım. Baştan sona okuyayım mı, yoksa özetleyip analiz mi edeyim? İçinden ne sorarsan da cevaplarım.");
    }

    public void doc(int mode, String question, boolean voice) {
        thinking = true;
        state();
        if (mode == Brain.DOC_READ) say("Tamam reis, belgeyi açıyom, bi dakka. Durdurmak için yüze ya da Sus tuşuna dokun.", voice);
        else if (mode == Brain.DOC_ANALYZE) say("Bi bakıvereyim reis, inceliyom.", voice);
        bg.execute(() -> {
            Brain.Answer a = Brain.askDoc(ctx, mode, question);
            main.post(() -> {
                thinking = false;
                if (a.reply == null) say(errorText(a.error), voice);
                else if (mode == Brain.DOC_READ) {
                    if (voice) {
                        log(BOT, a.reply.length() > 700 ? a.reply.substring(0, 700) + " …(devamı sesli okunuyor)" : a.reply);
                        Speaker.get(ctx).say(a.reply);
                    } else log(BOT, a.reply);
                } else say(a.reply, voice);
                state();
            });
        });
    }

    private static String errorText(String e) {
        if ("nokey".equals(e)) return "Reis, beynimi çalıştırmak için Ayarlar'a ücretsiz Gemini anahtarını girmen lazım. Notlar, mesajlar ve hata kodları anahtarsız da çalışıyor.";
        if ("ERRKEY".equals(e)) return "Reis, Gemini anahtarı hatalı görünüyor. Ayarlardan bir kontrol et.";
        if ("ERR429".equals(e)) return "Reis, ücretsiz kotamız doldu, biraz sonra tekrar sor.";
        if ("nodoc".equals(e)) return "Reis, yüklü bir PDF yok. PDF tuşuna basıp dosyayı seç.";
        if ("big".equals(e)) return "Reis, bu dosya telefona ağır geldi. Daha küçük bir PDF dene.";
        if ("net".equals(e)) return "Reis, internete ulaşamadım. Bağlantıya bir bak.";
        return "Reis, bir aksilik oldu, bir daha söyler misin?";
    }

    // ------------------------------------------------------------------
    // WhatsApp
    // ------------------------------------------------------------------

    /** WaListener yeni mesaj gelince çağırır. */
    public void onMessage(G.Msg m, int count) {
        Ui u = ui;
        if (u != null) main.post(u::onState);
        if (!G.power(ctx) || !G.active(ctx)) return;
        if (!G.p(ctx).getBoolean("announce", true)) return;
        if (replyText != null || waitDictation) return; // reis bir şey yazdırırken araya girme
        if (count > 1) {
            say("Reis, " + count + " yeni WhatsApp mesajı var. Mesajları oku dersen okurum.");
            return;
        }
        offered = m;
        m.read = true;
        if (G.p(ctx).getBoolean("read_content", true)) say("Reis, " + m.sender + " yazmış: " + m.text + ". Cevap yazayım mı?");
        else say("Reis, " + m.sender + " WhatsApp'tan yazdı. Okuyayım mı?");
    }

    private void readMessages(boolean voice) {
        List<G.Msg> un = G.unread();
        if (un.isEmpty()) {
            G.Msg last = G.lastMsg();
            if (last == null) { say("Yeni mesaj yok reis.", voice); return; }
            offered = last;
            say("Yeni mesaj yok reis. Son mesaj " + last.sender + "'den: " + last.text + ". Cevap yazayım mı?", voice);
            return;
        }
        StringBuilder sb = new StringBuilder("Reis, " + un.size() + " mesaj var. ");
        int n = 0;
        for (G.Msg m : un) {
            if (n++ >= 6) break;
            sb.append(m.sender).append(" diyor ki: ").append(m.text).append(". ");
            m.read = true;
        }
        offered = un.get(Math.min(un.size(), 6) - 1);
        sb.append("Cevap yazayım mı?");
        say(sb.toString(), voice);
    }

    private void askConfirm(String text, boolean voice) {
        if (replyTarget == null) replyTarget = G.lastMsg();
        if (replyTarget == null) { say("Reis, cevaplanacak mesaj bulamadım.", voice); return; }
        replyText = text.trim();
        say(replyTarget.sender + "'e şunu yazıyorum reis: " + replyText + ". Göndereyim mi?", voice);
    }

    private void sendReply(boolean voice) {
        G.Msg t = replyTarget;
        String text = replyText;
        replyTarget = null;
        replyText = null;
        if (t == null || text == null) { say("Reis, bir şey kaçtı, tekrar söyle.", voice); return; }
        if (t.reply != null) {
            try {
                RemoteInput[] ins = t.reply.getRemoteInputs();
                Intent fill = new Intent();
                Bundle b = new Bundle();
                for (RemoteInput ri : ins) b.putCharSequence(ri.getResultKey(), text);
                RemoteInput.addResultsToIntent(ins, fill, b);
                t.reply.actionIntent.send(ctx, 0, fill);
                say("Gönderdim reis. " + t.sender + "'e yazdım.", voice);
                return;
            } catch (Exception ignored) { }
        }
        // bildirim kapandıysa: WhatsApp'ı metin hazır açar, reis kişiyi seçer
        openWhatsApp(text);
        say("Reis, bildirim kapanmış, doğrudan gönderemedim. WhatsApp'ı mesaj hazır açtım, " + t.sender + "'i seçip gönder.", voice);
    }

    private void whatsappNew(String cmd, String c, boolean voice) {
        // "whatsapp'tan ahmet'e yaz yarın geliyorum"
        Matcher m = Pattern.compile("(?:whatsapp|vatsap)\\S*\\s+(.+?)['’]?(?:ye|ya|e|a|ne|na)\\s+(?:yaz|gönder|at|de ki|söyle)\\s*(.*)$").matcher(c);
        String name = null, text = null;
        if (m.find()) {
            name = m.group(1).trim();
            int start = cmd.length() - m.group(2).length();
            text = start >= 0 && start <= cmd.length() ? cmd.substring(start).trim() : m.group(2);
        }
        G.Msg target = name == null ? null : G.findSender(name);
        if (target != null && text != null && !text.isEmpty()) {
            replyTarget = target;
            askConfirm(text, voice);
            return;
        }
        if (text == null || text.isEmpty()) { say("Reis, kime ne yazayım? Mesela: WhatsApp'tan Ahmet'e yaz, akşam geliyorum.", voice); return; }
        openWhatsApp(text);
        say("Reis, WhatsApp'ı mesaj hazır açtım" + (name != null ? ", " + name + "'i seçip gönder." : ", kişiyi seçip gönder."), voice);
    }

    private void openWhatsApp(String text) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                    .setPackage("com.whatsapp").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception e) {
            try {
                Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                        .setPackage("com.whatsapp.w4b").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
            } catch (Exception ignored) { }
        }
    }

    // ------------------------------------------------------------------
    private void readNotes(boolean voice) {
        JSONArray n = G.notes(ctx);
        if (n.length() == 0) { say("Hiç notun yok reis.", voice); return; }
        StringBuilder sb = new StringBuilder("Reis, " + n.length() + " notun var. ");
        int from = Math.max(0, n.length() - 10);
        for (int i = from; i < n.length(); i++) {
            JSONObject o = n.optJSONObject(i);
            if (o != null) sb.append(i - from + 1).append(": ").append(o.optString("t")).append(". ");
        }
        say(sb.toString(), voice);
    }

    private static String first(String c) {
        String t = c.replaceAll("[^\\p{L}\\p{N} ]", " ").trim();
        int sp = t.indexOf(' ');
        return sp < 0 ? t : t.substring(0, sp);
    }

    private static boolean yes(String c) {
        String w = first(c);
        if (c.startsWith("boş ver")) return false;
        String[] k = {"evet", "he", "hee", "heh", "tamam", "tamamdır", "gönder", "olur", "aynen", "yaz", "yolla", "at", "tabi", "tabii", "doğru", "onayla", "hadi", "okey", "ok", "evt"};
        for (String s : k) if (w.equals(s)) return true;
        return false;
    }

    private static boolean no(String c) {
        String w = first(c);
        if (c.startsWith("boş ver")) return true;
        String[] k = {"hayır", "yok", "iptal", "vazgeç", "vazgeçtim", "gönderme", "yazma", "dur", "boşver", "istemez", "istemiyorum", "hayir"};
        for (String s : k) if (w.equals(s)) return true;
        return false;
    }

    private static boolean startsAny(String c, String... k) {
        for (String s : k) if (c.startsWith(s)) return true;
        return false;
    }

    private static int indexAny(String c, String... k) {
        for (String s : k) { int i = c.indexOf(s); if (i >= 0) { lastKeyLen = s.length(); return i; } }
        return -1;
    }

    private static int lastKeyLen = 0;

    private static int keyLen(String c, int i) { return lastKeyLen; }
}
