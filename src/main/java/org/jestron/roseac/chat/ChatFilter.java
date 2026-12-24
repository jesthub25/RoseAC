package org.jestron.roseac.chat;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Yasakli kelime, reklam ve buyuk harf denetimi. Desenler bir kez derlenir; her is parcacigindan kullanilabilir. */
public final class ChatFilter {

    /** Yasakli kelime. "orospu*" yazilirsa bununla baslayan her kelime. */
    public static final class Word {
        public final String text;
        public final long ms;
        public final String reason;
        final boolean open;
        private final Pattern pattern;

        public Word(String text, long ms, String reason) {
            String t = normalize(text).trim();
            this.open = t.endsWith("*");
            this.text = open ? t.substring(0, t.length() - 1).trim() : t;
            this.ms = ms;
            this.reason = reason;
            // Onunde harf ya da rakam olamaz: "am!" yakalanir, "arabam" yakalanmaz
            this.pattern = Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(this.text) + (open ? "" : "(?![\\p{L}\\p{N}])"));
        }

        boolean equalTo(String word) {
            return open ? word.startsWith(text) : word.equals(text);
        }
    }

    private static final Locale TURKISH = new Locale("tr", "TR");
    /** Harfin ustunde kalan ayri nokta ve gorunmez karakterler. */
    private static final Pattern INVISIBLE = Pattern.compile("[\\u0307\\u00AD\\u200B-\\u200F\\u2060\\uFEFF]");
    /** Kiril harfleri Latin ikizleriyle ayni gorunur. */
    private static final String TWINS = "аеоіскрѕ", LATIN = "aeoickps";
    /** Kelimenin icine sokulan isaretler. */
    private static final Pattern STUFFING = Pattern.compile("[.,\\-_*'’`|/\\\\~+:;\"()\\[\\]]+");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final Pattern STRETCHED = Pattern.compile("(\\p{L})\\1{2,}");
    private static final Pattern IP = Pattern.compile("(?<![\\d.])(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})(?![\\d.])(?::\\d{2,5})?");
    /** Etiket sayisi sinirli: "a.a.a.a..." dolu bir kitap denetimi tikamasin. */
    private static final Pattern HOST = Pattern.compile("(?<![\\p{L}\\p{N}@-])((?:[a-z0-9][a-z0-9-]{0,62}\\.){1,6}(?:com|net|org|gg|xyz|tr|eu|tk|ml|ga|site|online|club|games|host|store|link|shop))(?![\\p{L}\\p{N}-])");
    /** "sunucu (nokta) com", "sunucu [.] com", "sunucu nokta com", "sunucu . com" */
    private static final Pattern DOTS = Pattern.compile(" ?[(\\[{]\\s*(?:nokta|dot|\\.) ?[)\\]}] ?| (?:nokta|dot) (?=(?:com|org|gg|xyz|tr)(?![\\p{L}\\p{N}]))| \\. ");

    private final List<Word> words;
    /** Butun kelimelerin baslangici tek desende: temiz iletide kelimelere tek tek bakilmaz. */
    private final Pattern any;
    private final List<Pattern> allowed = new ArrayList<>();
    private final Set<String> hosts = new LinkedHashSet<>();
    private final boolean hidden;

    /**
     * @param allowed icinde yasakli kelime gecse de sayilmayacak sozler
     * @param hosts   reklam sayilmayan adresler
     * @param hidden  "s.i.k", "s1k", "siiik" gibi gizlenmis yazimlar da yakalansin
     */
    public ChatFilter(List<Word> words, Collection<String> allowed, Collection<String> hosts, boolean hidden) {
        this.words = words;
        this.hidden = hidden;
        this.any = Pattern.compile("(?<![\\p{L}\\p{N}])(?:" + words.stream().map(w -> Pattern.quote(w.text)).collect(Collectors.joining("|")) + ")");
        for (String s : allowed) {
            String t = normalize(s).trim();
            if (!t.isEmpty()) {
                this.allowed.add(Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(t).replace(" ", "\\E\\s+\\Q") + "(?![\\p{L}\\p{N}])"));
            }
        }
        for (String s : hosts) {
            this.hosts.add(s.trim().toLowerCase(Locale.ROOT).replaceFirst("^https?://", "").replaceFirst("/.*$", ""));
        }
        this.hosts.remove("");
    }

    /** Turkce kucuk harf: "ı" ile "i" ayri kalir, yoksa "sık sık" yasakli kelime sanilir. */
    public static String normalize(String text) {
        String s = INVISIBLE.matcher(Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(TURKISH)).replaceAll("");
        StringBuilder b = null;
        for (int i = 0; i < s.length(); i++) {
            int at = TWINS.indexOf(s.charAt(i));
            if (at >= 0) {
                b = b == null ? new StringBuilder(s) : b;
                b.setCharAt(i, LATIN.charAt(at));
            }
        }
        return b == null ? s : b.toString();
    }

    public List<Word> words() {
        return words;
    }

    /** @return gecen yasakli kelime; yoksa null */
    public Word swear(String message) {
        if (words.isEmpty()) {
            return null;
        }
        String s = normalize(message);
        for (Pattern p : allowed) {
            // Yerine kalan isaret, iki yanindaki harfleri birbirine degdirmez
            s = p.matcher(s).replaceAll(" \u0001 ");
        }
        if (any.matcher(s).find()) {
            for (Word w : words) {
                if (w.pattern.matcher(s).find()) {
                    return w;
                }
            }
        }
        return hidden ? disguised(s) : null;
    }

    private static boolean edge(char c) {
        return !Character.isLetterOrDigit(c) && c != '@' && c != '$' && c != '€';
    }

    /** Bastaki ve sondaki isaretler olmadan. */
    private static String trimmed(String s) {
        int from = 0, to = s.length();
        while (from < to && edge(s.charAt(from))) {
            from++;
        }
        while (to > from && edge(s.charAt(to - 1))) {
            to--;
        }
        return s.substring(from, to);
    }

    private static boolean stretched(String t) {
        for (int i = 2; i < t.length(); i++) {
            if (t.charAt(i) == t.charAt(i - 1) && t.charAt(i) == t.charAt(i - 2)) {
                return true;
            }
        }
        return false;
    }

    private Word disguised(String s) {
        StringBuilder letters = new StringBuilder();
        int run = 0;
        for (String raw : SPACES.split(s + " \u0001")) {
            String t = trimmed(raw);
            // s i k: tek harfli kelimeler yan yana
            if (t.length() == 1 && Character.isLetterOrDigit(t.charAt(0))) {
                letters.append(t);
                run++;
                continue;
            }
            if (run > 0) {
                Word w = run > 2 ? find(letters.toString()) : null;
                if (w != null) {
                    return w;
                }
                letters.setLength(0);
                run = 0;
            }
            if (t.length() < 3) {
                continue;
            }
            String joined = STUFFING.matcher(t).replaceAll("");
            boolean digits = joined.indexOf('0') >= 0 || joined.indexOf('1') >= 0;
            Word w = find(joined);
            if (w == null && digits && (w = find(joined.replace('0', 'o').replace('1', 'i'))) == null) {
                w = find(joined.replace('0', 'ö').replace('1', 'ı'));
            }
            if (w != null) {
                return w;
            }
        }
        return null;
    }

    /** Kisa kelimelerde ("am") gizlenmis yazim aranmaz: "4m", "a.m." gibi masum yazilar takilirdi. */
    private Word find(String t) {
        String plain = t;
        int digits = 0;
        for (int i = 0; i < t.length(); i++) {
            digits += Character.isLetter(t.charAt(i)) ? 0 : 1;
        }
        if (digits > 0 && t.length() - digits >= 2) {
            plain = t.replace('3', 'e').replace('4', 'a').replace('5', 's').replace('@', 'a').replace('$', 's').replace('!', 'i').replace('€', 'e');
        }
        plain = stretched(plain) ? STRETCHED.matcher(plain).replaceAll("$1") : plain;
        for (Word w : words) {
            if (w.text.length() >= 3 && w.equalTo(plain)) {
                return w;
            }
        }
        return null;
    }

    /** @return iletideki yabanci sunucu ya da site adresi; yoksa null */
    public String ad(String message) {
        if (message.indexOf('.') < 0 && !message.toLowerCase(Locale.ROOT).contains("nokta") && !message.toLowerCase(Locale.ROOT).contains("dot")) {
            return null;
        }
        // Bosluklar tek olur: binlerce bosluk iceren kitap sunucuyu bekletmesin
        String s = SPACES.matcher(message.toLowerCase(Locale.ROOT)).replaceAll(" ");
        String found = address(s);
        return found != null ? found : address(DOTS.matcher(s).replaceAll("."));
    }

    private String address(String s) {
        Matcher m = IP.matcher(s);
        while (m.find()) {
            boolean real = true;
            for (int i = 1; i <= 4; i++) {
                real &= Integer.parseInt(m.group(i)) <= 255;
            }
            if (real && !hosts.contains(m.group().replaceFirst(":.*", "")) && !hosts.contains(m.group())) {
                return m.group();
            }
        }
        m = HOST.matcher(s);
        while (m.find()) {
            String host = m.group(1);
            if (hosts.stream().noneMatch(h -> host.equals(h) || host.endsWith("." + h))) {
                return host;
            }
        }
        return null;
    }

    /** Bagirarak yazilani kucuk harfe cevirir; oyuncunun iletisi yine gider. @param percent 0 = kapali */
    public static String calm(String message, int percent, int min) {
        int upper = 0, letters = 0;
        for (int i = 0; i < message.length(); i++) {
            char c = message.charAt(i);
            letters += Character.isLetter(c) ? 1 : 0;
            upper += Character.isUpperCase(c) ? 1 : 0;
        }
        if (percent <= 0 || letters < min || upper * 100 < letters * percent) {
            return message;
        }
        String low = message.toLowerCase(TURKISH);
        for (int i = 0; i < low.length(); i++) {
            if (Character.isLetter(low.charAt(i))) {
                return low.substring(0, i) + low.substring(i, i + 1).toUpperCase(TURKISH) + low.substring(i + 1);
            }
        }
        return low;
    }
}
