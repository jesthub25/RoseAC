package org.jestron.roseac.config;

import java.util.ArrayList;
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
