package org.jestron.roseac.discord;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** Sunucu konsoluna yazilan her satiri dinler (log4j). Satirlar degistirilmez, yalnizca kopyalanir. */
final class Tap extends AbstractAppender {

    /** Konsoldaki bir ileti. */
    static final class Line {
        final long time;
        final String thread;
        final String level;
        final String logger;
        final String text;

        Line(long time, String thread, String level, String logger, String text) {
            this.time = time;
            this.thread = thread;
            this.level = level;
            this.logger = logger;
            this.text = text;
        }
    }

    /** log4j ada gore kaldirir: bot degisirken eskisi giderken yenisini de susturmasin. */
    private static final AtomicInteger COUNT = new AtomicInteger();

    private final Consumer<Line> to;

    private Tap(Consumer<Line> to) {
        super("RoseAC-konsol-" + COUNT.incrementAndGet(), null, null);
        this.to = to;
    }

    /** @return dinleyici; sunucunun kayit sistemi taninmiyorsa null */
    static Tap open(Consumer<Line> to) {
        try {
            Logger root = LogManager.getRootLogger();
            if (!(root instanceof org.apache.logging.log4j.core.Logger)) {
                return null;
            }
            Tap t = new Tap(to);
            t.start();
            ((org.apache.logging.log4j.core.Logger) root).addAppender(t);
            return t;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    void close() {
        try {
            ((org.apache.logging.log4j.core.Logger) LogManager.getRootLogger()).removeAppender(this);
            stop();
        } catch (RuntimeException | LinkageError ignored) {
            // Kayit sistemi zaten kapanmis
        }
    }

    @Override
    public void append(LogEvent e) {
        // Olay nesnesi yeniden kullanilabilir: gereken her sey hemen kopyalanir
        try {
            StringBuilder b = new StringBuilder(e.getMessage() == null ? "" : e.getMessage().getFormattedMessage());
            Throwable t = e.getThrown();
            if (t != null) {
                b.append('\n').append(t);
                StackTraceElement[] s = t.getStackTrace();
                for (int i = 0; i < Math.min(4, s.length); i++) {
                    b.append("\n    ").append(s[i]);
                }
            }
            to.accept(new Line(e.getTimeMillis(), e.getThreadName(), e.getLevel().name(), e.getLoggerName(), b.toString()));
        } catch (RuntimeException ignored) {
            // Kayit icindeki hata yeniden kayit uretmemeli
        }
    }
}
