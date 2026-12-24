package org.jestron.roseac.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Iki seviyeli bir YAML dosyasinda tek degeri, yorumlari ve sirayi bozmadan degistirir. */
public final class YamlEditor {

    private YamlEditor() {
    }

    /** En ustteki tek satirlik bir degeri degistirir; yoksa sona ekler. */
    public static List<String> setTop(List<String> source, String key, String value) {
        List<String> lines = new ArrayList<>(source);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.startsWith(key + ":")) {
                int hash = line.indexOf(" #");
                lines.set(i, key + ": " + value + (hash < 0 ? "" : line.substring(hash)));
                return lines;
            }
        }
        lines.add("");
        lines.add(key + ": " + value);
        return lines;
    }

    static final List<String> RETENTION = Arrays.asList(
            "  # Her ihlal kendi zamanından itibaren bu kadar saklanır, sonra kalıcı silinir ve kapladığı yer boşaltılır.",
            "  # Örnek: 3d ise 12.10.2026 18:30'daki ihlal 15.10.2026 18:30'da silinir.",
            "  # 30m (dakika), 12h (saat), 3d (gün), 1w (hafta); 0 = hiç silinmez. Günlük dosyalar da buna uyar.");
    static final List<String> PUNISHED = Arrays.asList(
            "  # Atılma ve ban kayıtları (kademeli ceza bunları sayar). 0 = hiç silinmez");

    /** saklama-gun satirini ve ustundeki aciklamayi yeni sure ayarlariyla degistirir. */
    static List<String> renameRetention(List<String> source, String value) {
        List<String> out = new ArrayList<>();
        for (String line : source) {
            if (!line.trim().startsWith("saklama-gun:")) {
                out.add(line);
                continue;
            }
            if (!out.isEmpty() && out.get(out.size() - 1).contains("eski kayıtlar silinir")) {
                out.remove(out.size() - 1);
            }
            out.addAll(RETENTION);
            out.add("  ihlal-suresi: " + value);
            out.addAll(PUNISHED);
            out.add("  ceza-suresi: 0");
        }
        return out;
    }

    /**
     * Ust bolume eksik bir alt bolum ekler (guncellemeyle gelen ayarlar kullanicinin dosyasinda da gorunsun).
     *
     * @param block alt bolumun aciklamalariyla satirlari
     */
    static List<String> addSection(List<String> source, String parent, List<String> block) {
        List<String> out = new ArrayList<>(source);
        int at = -1;
        for (int i = 0; i < out.size(); i++) {
            String line = out.get(i);
            if (line.startsWith(parent + ":")) {
                at = i + 1;
            } else if (at > 0 && !line.isEmpty() && !line.startsWith(" ") && !line.startsWith("\t")) {
                break;
            } else if (at > 0 && !line.trim().isEmpty()) {
                at = i + 1;
            }
        }
        if (at < 0) {
            return out;
        }
        List<String> add = new ArrayList<>(block);
        add.add(0, "");
        out.addAll(at, add);
        return out;
    }

    /** Jar icindeki dosyadan bir alt bolumu, hemen ustundeki aciklamalarla birlikte alir. */
    static List<String> section(List<String> source, String child) {
        int start = -1;
        for (int i = 0; i < source.size(); i++) {
            if (source.get(i).equals("  " + child + ":")) {
                start = i;
                break;
            }
        }
        if (start < 0) {
            return new ArrayList<>();
        }
        int from = start, to = start + 1;
        while (from > 0 && source.get(from - 1).startsWith("  #")) {
            from--;
        }
        while (to < source.size() && source.get(to).startsWith("    ")) {
            to++;
        }
        return new ArrayList<>(source.subList(from, to));
    }

    /** Jar icindeki dosyadan ust seviye bir bolumu, hemen ustundeki aciklamalarla birlikte alir. */
    static List<String> top(List<String> source, String key) {
        int start = source.indexOf(key + ":");
        if (start < 0) {
            return new ArrayList<>();
        }
        int from = start, to = start + 1;
        while (from > 0 && source.get(from - 1).startsWith("#")) {
            from--;
        }
        while (to < source.size() && source.get(to).startsWith("  ")) {
            to++;
        }
        return new ArrayList<>(source.subList(from, to));
    }

    /** Dosyanin sonuna, araya bos satir koyarak ekler. */
    static List<String> append(List<String> source, List<String> block) {
        List<String> out = new ArrayList<>(source);
        out.add("");
        out.addAll(block);
        return out;
    }

    public static List<String> set(List<String> source, String section, String key, String value) {
        List<String> lines = new ArrayList<>(source);
        int head = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).matches("['\"]?" + java.util.regex.Pattern.quote(section) + "['\"]?\\s*:.*")) {
                head = i;
                break;
            }
        }
        if (head < 0) {
            lines.add(section + ":");
            lines.add("  " + key + ": " + value);
            return lines;
        }
        int end = head + 1;
        while (end < lines.size() && (lines.get(end).isEmpty() || lines.get(end).startsWith(" ") || lines.get(end).startsWith("#"))) {
            String line = lines.get(end);
            String body = line.trim();
            if (line.startsWith(" ") && body.startsWith(key + ":")) {
                String rest = body.substring(key.length() + 1);
                int hash = rest.indexOf(" #");
                String comment = hash < 0 ? "" : " " + rest.substring(hash).trim();
                lines.set(end, line.substring(0, line.indexOf(key)) + key + ": " + value + comment);
                return lines;
            }
            end++;
        }
        lines.add(head + 1, "  " + key + ": " + value);
        return lines;
    }
}
