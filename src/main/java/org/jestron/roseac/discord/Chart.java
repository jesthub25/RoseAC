package org.jestron.roseac.discord;

import org.jestron.roseac.Stats;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Oyuncu ve TPS grafigi (PNG). Yazilar kendi piksel harfleriyle cizilir: yazi tipi kurulu olmayan sunucularda da calisir. */
final class Chart {

    private static final int W = 900;
    private static final int H = 430;
    private static final int LEFT = 58;
    private static final int RIGHT = 18;
    private static final Color BACK = new Color(0x18141C);
    private static final Color GRID = new Color(0x34293A);
    private static final Color TEXT = new Color(0xC9B8C4);
    private static final Color ROSE = new Color(0xFF2E63);
    private static final Color GREEN = new Color(0x4CAF50);

    /** 3x5 harfler; her satir uc bit. */
    private static final String KEYS = "0123456789:.-ABCDEGIKLMNOPRSTUVYZ ";
    private static final int[][] GLYPHS = {
            {7, 5, 5, 5, 7}, {2, 6, 2, 2, 7}, {7, 1, 7, 4, 7}, {7, 1, 3, 1, 7}, {5, 5, 7, 1, 1}, {7, 4, 7, 1, 7}, {7, 4, 7, 5, 7}, {7, 1, 1, 2, 2}, {7, 5, 7, 5, 7}, {7, 5, 7, 1, 7},
            {0, 2, 0, 2, 0}, {0, 0, 0, 0, 2}, {0, 0, 7, 0, 0},
            {2, 5, 7, 5, 5}, {6, 5, 6, 5, 6}, {7, 4, 4, 4, 7}, {6, 5, 5, 5, 6}, {7, 4, 6, 4, 7}, {7, 4, 5, 5, 7}, {7, 2, 2, 2, 7}, {5, 5, 6, 5, 5}, {4, 4, 4, 4, 7}, {5, 7, 7, 5, 5},
            {6, 5, 5, 5, 5}, {7, 5, 5, 5, 7}, {7, 5, 7, 4, 4}, {6, 5, 6, 5, 5}, {7, 4, 7, 1, 7}, {7, 2, 2, 2, 2}, {5, 5, 5, 5, 7}, {5, 5, 5, 5, 2}, {5, 5, 2, 2, 2}, {7, 1, 2, 4, 7}, {0, 0, 0, 0, 0}};

    private Chart() {
    }

    /** @return PNG; bu Java kurulumunda cizim yapilamiyorsa null */
    static byte[] png(List<Stats.Sample> samples, int minutes) {
        try {
            System.setProperty("java.awt.headless", "true");
            return draw(thin(samples, minutes / 288), minutes);
        } catch (IOException | RuntimeException | LinkageError | InternalError e) {
            return null;
        }
    }

    /** Uzun surelerde dakikalar birlestirilir: en cok oyuncu, en dusuk TPS. */
    static List<Stats.Sample> thin(List<Stats.Sample> in, int size) {
        if (size < 2) {
            return in;
        }
        List<Stats.Sample> out = new ArrayList<>();
        for (Stats.Sample s : in) {
            Stats.Sample last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && last.minute / size == s.minute / size) {
                out.set(out.size() - 1, new Stats.Sample(s.minute, Math.min(last.tps, s.tps), Math.max(last.players, s.players)));
            } else {
                out.add(s);
            }
        }
        return out;
    }

    private static byte[] draw(List<Stats.Sample> samples, int minutes) throws IOException {
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(BACK);
        g.fillRect(0, 0, W, H);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        int end = samples.isEmpty() ? (int) (System.currentTimeMillis() / 60_000L) : samples.get(samples.size() - 1).minute, start = end - minutes;
        int most = 0, now = 0;
        float worst = 20, tps = 20;
        for (Stats.Sample s : samples) {
            most = Math.max(most, s.players);
            worst = Math.min(worst, s.tps);
            now = s.players;
            tps = s.tps;
        }
        int step = step(most), top = Math.max(step * 4, (most + step) / step * step);
        text(g, "OYUNCU", LEFT, 16, 3, ROSE);
        text(g, now + "  EN COK " + most, LEFT + 90, 16, 3, TEXT);
        panel(g, samples, start, end, 42, 210, 0, top, step, true, ROSE);
        text(g, "TPS", LEFT, 262, 3, GREEN);
        text(g, String.format(Locale.ROOT, "%.1f  EN AZ %.1f", tps, worst), LEFT + 54, 262, 3, TEXT);
        panel(g, samples, start, end, 288, 388, 0, 20, 5, false, GREEN);
        // Saatler
        int every = minutes <= 60 ? 10 : minutes <= 360 ? 60 : 180;
        SimpleDateFormat f = new SimpleDateFormat("HH:mm", Locale.ROOT);
        for (int m = (start / every + 1) * every; m <= end; m += every) {
            int x = x(m, start, end);
            String s = f.format(new Date(m * 60_000L));
            int w = width(s, 2);
            if (x - w / 2 > LEFT - 10 && x + w / 2 < W - 4) {
                text(g, s, x - w / 2, 402, 2, TEXT);
            }
        }
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(img, "png", out)) {
            throw new IOException("PNG yazilamiyor");
        }
        return out.toByteArray();
    }

    static int step(int most) {
        int[] nice = {1, 2, 5, 10, 20, 25, 50, 100, 200, 250, 500, 1000};
        for (int n : nice) {
            if (most <= n * 5) {
                return n;
            }
        }
        return Math.max(1, most / 5);
    }

    private static int x(int minute, int start, int end) {
        return LEFT + (int) Math.round((double) (minute - start) / Math.max(1, end - start) * (W - LEFT - RIGHT));
    }

    private static void panel(Graphics2D g, List<Stats.Sample> samples, int start, int end, int y1, int y2, int min, int max, int step, boolean players, Color color) {
        g.setStroke(new BasicStroke(1));
        for (int v = min; v <= max; v += step) {
            int y = y2 - (int) Math.round((double) (v - min) / (max - min) * (y2 - y1));
            g.setColor(GRID);
            g.drawLine(LEFT, y, W - RIGHT, y);
            String s = String.valueOf(v);
            text(g, s, LEFT - 10 - width(s, 2), y - 5, 2, TEXT);
        }
        Path2D line = null, area = null;
        int last = 0, lastX = 0;
        for (Stats.Sample s : samples) {
            int x = x(s.minute, start, end);
            double y = y2 - Math.max(0, Math.min(1, ((players ? s.players : s.tps) - min) / (double) (max - min))) * (y2 - y1);
            if (line == null || s.minute - last > 11) {
                // Sunucu kapaliyken bosluk kalir
                paint(g, line, area, lastX, y1, y2, color);
                line = new Path2D.Double();
                area = new Path2D.Double();
                line.moveTo(x, y);
                area.moveTo(x, y2);
                area.lineTo(x, y);
            } else {
                line.lineTo(x, y);
                area.lineTo(x, y);
            }
            last = s.minute;
            lastX = x;
        }
        paint(g, line, area, lastX, y1, y2, color);
    }

    private static void paint(Graphics2D g, Path2D line, Path2D area, int x, int y1, int y2, Color c) {
        if (line == null) {
            return;
        }
        area.lineTo(x, y2);
        area.closePath();
        g.setPaint(new GradientPaint(0, y1, new Color(c.getRed(), c.getGreen(), c.getBlue(), 120), 0, y2, new Color(c.getRed(), c.getGreen(), c.getBlue(), 10)));
        g.fill(area);
        g.setColor(c);
        g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(line);
    }

    private static int width(String s, int size) {
        return s.length() * 4 * size - size;
    }

    private static void text(Graphics2D g, String s, int x, int y, int size, Color c) {
        g.setColor(c);
        for (char ch : s.toCharArray()) {
            int[] rows = GLYPHS[Math.max(0, KEYS.indexOf(ch) < 0 ? KEYS.length() - 1 : KEYS.indexOf(ch))];
            for (int r = 0; r < 5; r++) {
                for (int k = 0; k < 3; k++) {
                    if ((rows[r] >> 2 - k & 1) != 0) {
                        g.fillRect(x + k * size, y + r * size, size, size);
                    }
                }
            }
            x += 4 * size;
        }
    }

    /** Resim yerine ya da yaninda kisa cizgi: en fazla n karakter. */
    static String spark(List<Stats.Sample> samples, int n) {
        if (samples.isEmpty()) {
            return "";
        }
        int first = samples.get(0).minute, span = Math.max(1, samples.get(samples.size() - 1).minute - first + 1);
        int width = Math.min(n, span);
        int[] v = new int[width];
        int max = 1;
        for (Stats.Sample s : samples) {
            int i = (int) ((long) (s.minute - first) * width / span);
            v[i] = Math.max(v[i], s.players);
            max = Math.max(max, s.players);
        }
        StringBuilder b = new StringBuilder();
        for (int x : v) {
            b.append((char) ('\u2581' + Math.min(7, x * 7 / max)));
        }
        return b.toString();
    }
}
