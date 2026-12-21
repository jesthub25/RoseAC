package org.jestron.roseac.world;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 1.16 icin blok durumu -> carpisma kutulari tablosu (1.17+ surumlerde Bukkit API yeterli). */
public final class ShapeTable {

    private static final class Entry {
        String[] props;
        String[][] values;
        short[] shapes;
    }

    private final List<Box[]> shapes = new ArrayList<>();
    private final Map<String, Entry> blocks = new HashMap<>();

    public static ShapeTable load(InputStream in) throws IOException {
        ShapeTable t = new ShapeTable();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("S ")) {
                    t.shapes.add(parseShape(line.substring(2)));
                } else if (line.startsWith("B ")) {
                    t.addBlock(line.split(" "));
                }
            }
        }
        return t;
    }

    private static Box[] parseShape(String s) {
        if (s.equals("-")) {
            return BlockInfo.EMPTY;
        }
        String[] parts = s.split(";");
        Box[] out = new Box[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String[] n = parts[i].split(",");
            out[i] = new Box(Double.parseDouble(n[0]), Double.parseDouble(n[1]), Double.parseDouble(n[2]),
                    Double.parseDouble(n[3]), Double.parseDouble(n[4]), Double.parseDouble(n[5]));
        }
        return out;
    }

    private void addBlock(String[] p) {
        Entry e = new Entry();
        int total = 1;
        if (p[2].equals("-")) {
            e.props = new String[0];
            e.values = new String[0][];
        } else {
            String[] props = p[2].split(";");
            e.props = new String[props.length];
            e.values = new String[props.length][];
            for (int i = 0; i < props.length; i++) {
                int eq = props[i].indexOf('=');
                e.props[i] = props[i].substring(0, eq);
                e.values[i] = props[i].substring(eq + 1).split("\\|");
                total *= e.values[i].length;
            }
        }
        e.shapes = new short[total];
        int k = 0;
        for (String run : p[3].split(",")) {
            int star = run.indexOf('*');
            short id = Short.parseShort(star < 0 ? run : run.substring(0, star));
            int count = star < 0 ? 1 : Integer.parseInt(run.substring(star + 1));
            while (count-- > 0) {
                e.shapes[k++] = id;
            }
        }
        blocks.put(p[1], e);
    }

    /**
     * @param data BlockData#getAsString ciktisi, orn. minecraft:oak_stairs[facing=north,half=top]
     * @return kutular; blok tabloda yoksa null
     */
    public Box[] find(String data) {
        int colon = data.indexOf(':');
        int bracket = data.indexOf('[');
        Entry e = blocks.get(data.substring(colon + 1, bracket < 0 ? data.length() : bracket));
        if (e == null) {
            return null;
        }
        int index = 0;
        if (e.props.length > 0) {
            Map<String, String> state = new HashMap<>();
            if (bracket >= 0) {
                for (String kv : data.substring(bracket + 1, data.length() - 1).split(",")) {
                    int eq = kv.indexOf('=');
                    state.put(kv.substring(0, eq), kv.substring(eq + 1));
                }
            }
            for (int i = 0; i < e.props.length; i++) {
                String v = state.get(e.props[i]);
                int at = -1;
                for (int j = 0; j < e.values[i].length; j++) {
                    if (e.values[i][j].equals(v)) {
                        at = j;
                    }
                }
                if (at < 0) {
                    return null;
                }
                index = index * e.values[i].length + at;
            }
        }
        return shapes.get(e.shapes[index]);
    }
}
