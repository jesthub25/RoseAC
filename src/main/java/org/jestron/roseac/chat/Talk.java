package org.jestron.roseac.chat;

import org.jestron.roseac.config.ChatRules;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;

/** Tek oyuncunun yazma hizi: ayni ileti, art arda ileti, yavas mod. */
final class Talk {

    enum Verdict { OK, SAME, FAST, MUTE }

    private static final long SAME_SPAN = 30_000L;
    private static final long FAST_SPAN = 5_000L;
    private static final long STRIKE_SPAN = 60_000L;

    private final Deque<Long> times = new ArrayDeque<>();
    private final Deque<Long> strikes = new ArrayDeque<>();
    private String last = "";
    private int same;
    private long lastSame;
    /** Son giden ileti. */
    private long sent;
    /** Son reklam haberi. */
    long told;

    private static void drop(Deque<Long> q, long before) {
        while (!q.isEmpty() && q.peek() < before) {
            q.poll();
        }
    }

    /** @return yavas modda kalan saniye; yazabilirse 0 */
    synchronized int left(long now, int slow) {
        long ms = slow <= 0 ? 0 : sent + slow * 1000L - now;
        return ms <= 0 ? 0 : (int) ((ms + 999) / 1000);
    }

    synchronized void sent(long now) {
        sent = now;
    }

    synchronized Verdict check(long now, String message, ChatRules r) {
        String s = message.toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{Punct}]+", "");
        s = s.isEmpty() ? message.trim() : s;
        same = s.equals(last) && now - lastSame < SAME_SPAN ? same + 1 : 1;
        last = s;
        lastSame = now;
        drop(times, now - FAST_SPAN);
        times.add(now);
        Verdict v = r.spamSame > 0 && same >= r.spamSame ? Verdict.SAME : r.spamFast > 0 && times.size() > r.spamFast ? Verdict.FAST : Verdict.OK;
        if (v == Verdict.OK) {
            return v;
        }
        drop(strikes, now - STRIKE_SPAN);
        strikes.add(now);
        if (r.spamStrikes > 0 && r.spamMute > 0 && strikes.size() >= r.spamStrikes) {
            strikes.clear();
            return Verdict.MUTE;
        }
        return v;
    }

    synchronized boolean idle(long now) {
        return now - Math.max(lastSame, sent) > 600_000L;
    }
}
