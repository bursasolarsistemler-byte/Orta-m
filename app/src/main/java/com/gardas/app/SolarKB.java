package com.gardas.app;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Güneş paneli ve tam sinüs akıllı (hibrit/off-grid) inverter bilgi bankası.
 * Kodlar Voltronic / Axpert tabanlı inverterlerde (Türkiye'de çok markanın içinde bu kart var) yaygın olanlardır.
 * İnternetsiz de çalışır.
 */
public final class SolarKB {
    private SolarKB() { }

    static final String[][] FAULT = {
            {"01", "Fan kilitli, inverter kapalıyken fan dönmüyor", "Cihazı kapat, fanın önünde toz veya engel var mı bak, temizle. Elle çevirdiğinde dönmüyorsa fanı değiştir."},
            {"02", "Aşırı sıcaklık", "Cihazı serin ve havadar yere al, fan ve hava kanallarını temizle, üstünü kapatma. Soğuyunca yükü azaltıp tekrar aç."},
            {"03", "Akü voltajı çok yüksek", "Akü tipi ve şarj voltajı ayarlarını kontrol et; lityumda BMS ayarına uygun olsun. Akü sayısı ve seri bağlantı doğru mu bak, jeneratör veya şebeke şarj akımını düşür."},
            {"04", "Akü voltajı çok düşük", "Aküyü jeneratörden ya da şebekeden şarj et, akü kablolarını ve sigortayı sık. Lityumsa BMS koruma kesmiş olabilir, BMS'yi uyandır. Düşük akü kesme ayarına da bak."},
            {"05", "Çıkış kısa devre ya da iç devrede aşırı ısınma", "Bütün yükleri ayır, çıkış kablolarında kısa devre ara, cihazı kapatıp aç. Yük yokken de veriyorsa servis lazım."},
            {"06", "Çıkış voltajı anormal, genelde çok yüksek", "Yükleri ayırıp cihazı yeniden başlat. Tekrarlıyorsa iç arızadır, servise göster."},
            {"07", "Aşırı yük, süre doldu", "Toplam yükü azalt. Klima, fırın, kettle, su ısıtıcı gibi büyük yükleri aynı anda çalıştırma, sonra yeniden başlat."},
            {"08", "DC bus voltajı çok yüksek", "Cihazı yeniden başlat, panel dizisinin voltajı cihaz sınırını aşıyor mu kontrol et. Kışın soğukta panel voltajı yükselir, buna dikkat. Tekrarlıyorsa servis."},
            {"09", "Bus yumuşak başlatma başarısız", "Cihazı tamamen kapatıp birkaç dakika bekle, tekrar aç. Devam ederse iç arıza, servis."},
            {"11", "Ana röle arızası", "Yeniden başlat; devam ederse röle arızasıdır, servis lazım."},
            {"51", "Aşırı akım ya da ani akım darbesi", "Kompresör, pompa, motor gibi ilk kalkışta çok akım çeken yükleri ayır, yeniden başlat. Bu yükleri tek tek aç."},
            {"52", "Bus voltajı çok düşük", "Akü bağlantılarını kontrol edip yeniden başlat. Tekrarlıyorsa servis."},
            {"53", "İnverter yumuşak başlatma başarısız", "Yeniden başlat, düzelmezse iç arıza, servis."},
            {"55", "AC çıkışta aşırı DC gerilim", "Yükleri ayırıp yeniden başlat; tekrar ederse servis."},
            {"56", "Akü bağlantısı açık", "Akü kablolarını, akü sigortasını ve DC şalterini kontrol et, lityumda BMS kesmiş olabilir."},
            {"57", "Akım sensörü arızalı", "İç arıza, servis lazım."},
            {"58", "Çıkış voltajı çok düşük", "Yükü azaltıp yeniden başlat. Tekrarlıyorsa servis."},
    };

    static final String[][] WARN = {
            {"01", "Fan kilitli, inverter çalışırken", "Fanı temizle ya da değiştir, yoksa cihaz ısınıp kapanır."},
            {"02", "Aşırı sıcaklık uyarısı", "Havalandırmayı artır, yükü azalt."},
            {"03", "Akü aşırı şarj oluyor", "Şarj voltajı ayarlarını ve akü tipini kontrol et."},
            {"04", "Akü zayıf", "Yükleri azalt, aküyü jeneratörden ya da şebekeden şarj et."},
            {"07", "Aşırı yük", "Bazı cihazları kapat, yükü düşür."},
            {"10", "Çıkış gücü düşürüldü, cihaz kendini kısıyor", "Genelde sıcaklık ya da giriş gerilimi yüzünden; havalandır, yükü azalt."},
            {"15", "Panelden gelen enerji düşük", "Bulut, gölge, kir ya da kış. Panelleri temizle, gölgeyi kontrol et. Kış aylarında normal sayılır."},
            {"16", "Bus başlarken şebeke girişi çok yüksek, 280 volt üstü", "Şebeke voltajını kontrol et, regülatör gerekebilir."},
            {"32", "İnverter ile ekran arasında iletişim hatası", "Ekran kablosunu ve soketini kontrol et."},
            {"E9", "Akü eşitleme yapılıyor", "Arıza değil, kurşun asit akülerde bakım şarjı. Lityumda eşitleme kapalı olmalı."},
            {"BP", "Akü bağlı değil", "Akü kablosu, sigorta, şalter ve BMS kontrol et."},
    };

    public static final String WINTER =
            "KIŞ VERİMİ: Kış aylarında (Kasım-Şubat) güneş paneli üretimi yaz aylarına göre yüzde 80'e kadar düşebilir. "
          + "Sebepleri: güneş alçakta, gün kısa, bulut, sis, kar ve gölge. Yani yazın günde 50 kWh üreten sistem kışın kötü günlerde 10 kWh'e iner. "
          + "Öneriler: panel eğimini kışa göre dikleştir (Bursa için yaklaşık 55 derece), kar ve tozu temizle, kış gölgesine dikkat et, "
          + "büyük yükleri öğlen saatlerine kaydır, lityum aküyü yüzde 20'nin altına indirme, jeneratör şarjını planla, gereksiz yükleri kapat. "
          + "Soğukta panel voltajı yükselir; dizideki panel sayısı inverterin maksimum PV voltajını geçmesin.";

    public static final String BASICS =
            "TAM SİNÜS AKILLI İNVERTER: Saf sinüs çıkış verir, hassas cihazlar ve motorlar için uygundur. Hibrit/off-grid akıllı inverterlerde MPPT şarj kontrol, "
          + "şebeke/jeneratör ile akü şarjı, çıkış önceliği (Güneş-Akü-Şebeke gibi) ve şarj önceliği ayarları vardır. "
          + "Lityum akülerde akü tipi ve BMS iletişimi doğru seçilmeli, kurşun asitte eşitleme ve float voltajları önemlidir. "
          + "Reis'in sistemi: Megacell 11 kW tam sinüs inverter, lityum akü, jeneratörle şarj.";

    /** Beyne verilecek bilgi bankası. */
    public static String prompt() {
        StringBuilder sb = new StringBuilder("\n\nGÜNEŞ ENERJİSİ BİLGİ BANKAN:\n").append(BASICS).append("\n").append(WINTER);
        sb.append("\nYaygın HATA (fault) kodları (Voltronic/Axpert tabanlı tam sinüs akıllı inverterler):");
        for (String[] f : FAULT) sb.append(" ").append(f[0]).append("=").append(f[1]).append(";");
        sb.append("\nYaygın UYARI (warning) kodları:");
        for (String[] w : WARN) sb.append(" ").append(w[0]).append("=").append(w[1]).append(";");
        sb.append("\nMarka/modele göre kodlar değişebilir; emin değilsen bunu söyle ve kılavuza bakmasını öner.");
        return sb.toString();
    }

    private static final Pattern ASK = Pattern.compile("(?U)(hata|arıza|ariza|fault|uyarı|uyari|ikaz|warning|alarm)\\w*");

    /** "hata kodu 04", "uyarı 15", "arıza kodu sıfır dört", "bp hatası" gibi soruları cevaplar. Bulamazsa null. */
    public static String lookup(String low) {
        Matcher am = ASK.matcher(low);
        if (!am.find()) return null;
        boolean warnFirst = am.group(1).startsWith("uyar") || am.group(1).startsWith("ikaz") || am.group(1).startsWith("warn");
        String code = extractCode(low.substring(am.start()));
        if (code == null) code = extractCode(low);
        if (code == null) return null;
        String[] hit = null;
        boolean isWarn = false;
        String[][] first = warnFirst ? WARN : FAULT, second = warnFirst ? FAULT : WARN;
        for (String[] r : first) if (r[0].equals(code)) { hit = r; isWarn = warnFirst; break; }
        if (hit == null) for (String[] r : second) if (r[0].equals(code)) { hit = r; isWarn = !warnFirst; break; }
        if (hit == null) return null;
        return "Reis, " + (isWarn ? "uyarı kodu " : "hata kodu ") + spoken(code) + ": " + hit[1] + ". Ne yapacaksın: " + hit[2]
                + " Not: bu, Voltronic tabanlı tam sinüs akıllı inverterlerdeki karşılığı. Senin cihazın kılavuzu farklı diyorsa onu esas al.";
    }

    private static String spoken(String code) {
        if (code.equals("BP")) return "b p";
        if (code.equals("E9")) return "e dokuz";
        return code;
    }

    private static final String[][] WORDS = {
            {"sıfır", "0"}, {"bir", "1"}, {"iki", "2"}, {"üç", "3"}, {"dört", "4"}, {"beş", "5"},
            {"altı", "6"}, {"yedi", "7"}, {"sekiz", "8"}, {"dokuz", "9"}, {"on", "10"},
            {"yirmi", "20"}, {"otuz", "30"}, {"kırk", "40"}, {"elli", "50"}};

    static String extractCode(String low) {
        String s = " " + low.replaceAll("[^\\p{L}\\p{N} ]", " ") + " ";
        if (s.matches("(?s).*\\bb\\s?p\\b.*") || s.contains(" bp ")) return "BP";
        if (s.matches("(?s).*\\be\\s?9\\b.*") || s.contains(" e dokuz ")) return "E9";
        // sayı kelimelerini rakama çevir
        StringBuilder out = new StringBuilder();
        for (String tok : s.trim().split("\\s+")) {
            String rep = tok;
            for (String[] w : WORDS) if (tok.equals(w[0])) { rep = w[1]; break; }
            out.append(rep).append(' ');
        }
        Matcher m = Pattern.compile("(\\d+)(?:\\s+(\\d))?").matcher(out.toString());
        while (m.find()) {
            String a = m.group(1), b = m.group(2);
            int n;
            try { n = Integer.parseInt(a); } catch (Exception e) { continue; }
            if (b != null && (n % 10 == 0) && n <= 50) n = (n == 0 ? 0 : n) + Integer.parseInt(b); // "elli bir" -> 51, "sıfır dört" -> 4
            if (n >= 0 && n < 100) return String.format(java.util.Locale.US, "%02d", n);
        }
        return null;
    }

    public static boolean isSolar(String low) {
        String[] k = {"panel", "güneş", "gunes", "solar", "invert", "invertör", "akü", "aku", "mppt", "jeneratör", "lityum",
                "bms", "verim", "kilovat", "kwh", "megacell", "hata kodu", "arıza kodu", "uyarı kodu", "sinüs", "şarj"};
        for (String s : k) if (low.contains(s)) return true;
        return false;
    }
}
