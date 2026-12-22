package org.jestron.roseac.net;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
import io.netty.channel.EventLoop;
import org.jestron.roseac.net.Pkt.Type;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;

/** Tek bir oyuncunun baglantisi: paketleri sirasiyla kuyruga alir ve gecikme islemlerini yonetir. */
public final class Connection extends ChannelDuplexHandler {

    public static final String NAME = "roseac";
    /** Cevrimici oyuncularin varlik numaralari: yalnizca bunlarin hareketi izlenir. */
    public static final Set<Integer> PLAYERS = ConcurrentHashMap.newKeySet();
    private static final double WORLD_LIMIT = 3.0E7;

    private final Channel channel;
    private final Consumer<Throwable> errors;
    public final Queue<Pkt> queue = new ConcurrentLinkedQueue<>();
    private ChannelHandlerContext context;

    // Yalnizca ag is parcaciginda degisir
    private final ArrayDeque<long[]> waiting = new ArrayDeque<>();
    private int sequence;
    private long window;
    private int windowCount;
    private int windowSwings;
    private long firstPing;
    private int movesUnanswered;
    /** Istemci (genelde vekil sunucudaki ViaVersion yuzunden) olcum paketini hic cevaplamiyor: onay sureden kestirilir. */
    private boolean deaf;

    public volatile int entityId;
    public volatile int packetLimit = 800;
    public volatile int sent;
    public volatile int acked;
    /** Cevaplanmayan en eski islemin gonderilme ani; yoksa 0. */
    public volatile long oldestWaiting;
    /** Son onaylanan islemin gonderildigi an: istemcinin en az gordugu sunucu zamani. */
    private long clock;
    public volatile boolean closed;
    /** Istemciden en az bir gercek cevap geldi. */
    public volatile boolean answered;
    /** Sunucunun bildigi ping (ms); cevap vermeyen istemcide onay zamanini kestirmek icin. */
    public volatile int serverPing;

    private Connection(Channel channel, int entityId, Consumer<Throwable> errors) {
        this.channel = channel;
        this.entityId = entityId;
        this.errors = errors;
        this.clock = System.nanoTime();
    }

    public static Connection attach(Channel channel, int entityId, Consumer<Throwable> errors) {
        Connection c = new Connection(channel, entityId, errors);
        channel.eventLoop().execute(() -> {
            ChannelPipeline p = channel.pipeline();
            if (p.get(NAME) != null) {
                p.remove(NAME);
            }
            if (p.get("packet_handler") != null) {
                p.addBefore("packet_handler", NAME, c);
            } else if (channel.isOpen()) {
                p.addLast(NAME, c);
            }
        });
        return c;
    }

    public void detach() {
        closed = true;
        channel.eventLoop().execute(() -> {
            if (channel.pipeline().get(NAME) == this) {
                channel.pipeline().remove(this);
            }
        });
    }

    @Override
    public void handlerAdded(ChannelHandlerContext ctx) {
        context = ctx;
    }

    public static boolean canPing() {
        return PingPackets.available();
    }

    /** Folia: oyuncunun kendi tikinde bir kez cagrilir. */
    public void tick() {
        if (closed || !PingPackets.available()) {
            return;
        }
        channel.eventLoop().execute(() -> {
            if (context != null && channel.isActive() && !context.isRemoved()) {
                ping(context, true);
            }
        });
    }

    /**
     * Butun baglantilarin tik paketi. Ag is parcacigini oyuncu basina degil, is parcacigi basina bir kez uyandirir:
     * uyandirma pahali bir sistem cagrisidir.
     */
    public static void tickAll(Collection<Connection> all) {
        if (!PingPackets.available() || all.isEmpty()) {
            return;
        }
        Map<EventLoop, List<Connection>> loops = new IdentityHashMap<>();
        for (Connection c : all) {
            if (!c.closed) {
                loops.computeIfAbsent(c.channel.eventLoop(), k -> new ArrayList<>()).add(c);
            }
        }
        for (Map.Entry<EventLoop, List<Connection>> e : loops.entrySet()) {
            List<Connection> list = e.getValue();
            e.getKey().execute(() -> {
                for (Connection c : list) {
                    if (c.context != null && c.channel.isActive() && !c.context.isRemoved()) {
                        c.ping(c.context, true);
                    }
                }
            });
        }
    }

    private void ping(ChannelHandlerContext ctx, boolean flush) {
        if (!PingPackets.available() || waiting.size() > 4000) {
            return;
        }
        try {
            int seq = ++sequence;
            int id = PingPackets.id(seq);
            Object packet = PingPackets.create(id);
            long now = System.nanoTime();
            if (firstPing == 0) {
                firstPing = now;
            }
            if (flush && !answered) {
                guess(now);
            }
            waiting.add(new long[]{seq, id, now});
            if (oldestWaiting == 0) {
                oldestWaiting = now;
            }
            sent = seq;
            if (flush) {
                ctx.writeAndFlush(packet);
            } else {
                ctx.write(packet);
            }
        } catch (ReflectiveOperationException e) {
            errors.accept(e);
        }
    }

    /** Hic cevap vermeyen istemcide eski islemler, gecikmenin cok ustunde bir sure sonra gorulmus sayilir. */
    private void guess(long now) {
        if (!deaf) {
            if (now - firstPing < 6_000_000_000L || movesUnanswered < 60) {
                return;
            }
            deaf = true;
        }
        long delay = (long) ((Math.max(50, serverPing) * 1.5 + 350) * 1_000_000L);
        while (!waiting.isEmpty() && now - waiting.peek()[2] > delay) {
            long[] w = waiting.poll();
            acked = (int) w[0];
            clock = w[2];
            Pkt p = new Pkt(Type.ACK);
            p.guessed = true;
            p.id = acked;
            p.clock = clock;
            p.latency = delay / 1.0E6;
            push(p);
        }
        long[] next = waiting.peek();
        oldestWaiting = next == null ? 0 : next[2];
    }

    private void push(Pkt p) {
        p.time = System.nanoTime();
        p.acked = acked;
        p.sent = sequence;
        queue.add(p);
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        boolean drop = false;
        try {
            drop = inbound(msg);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            errors.accept(e);
        }
        if (!drop) {
            super.channelRead(ctx, msg);
        }
    }

    private boolean inbound(Object msg) throws ReflectiveOperationException {
        long now = System.nanoTime();
        if (now - window > 1_000_000_000L) {
            window = now;
            windowCount = 0;
            windowSwings = 0;
        }
        if (++windowCount > packetLimit) {
            if (windowCount == packetLimit + 1) {
                Pkt f = new Pkt(Type.FLOOD);
                f.id = windowCount;
                push(f);
            }
            return true;
        }
        Pkt p = PacketReader.read(msg);
        if (p == null) {
            return false;
        }
        switch (p.type) {
            case ACK:
                return acknowledge(p, now);
            case MOVE:
                if (!answered) {
                    movesUnanswered++;
                }
                if (p.hasPos && !(finite(p.x) && finite(p.y) && finite(p.z)) || p.hasRot && !(finite(p.yaw) && finite(p.pitch))
                        || p.hasPos && (Math.abs(p.x) > WORLD_LIMIT || Math.abs(p.z) > WORLD_LIMIT || Math.abs(p.y) > 2.0E7)) {
                    bad("gecersiz konum");
                    return true;
                }
                break;
            case VEHICLE:
                if (!(finite(p.x) && finite(p.y) && finite(p.z))) {
                    bad("gecersiz arac konumu");
                    return true;
                }
                break;
            case SLOT:
                if (p.id < 0 || p.id > 8) {
                    bad("gecersiz yuva " + p.id);
                    return true;
                }
                break;
            case SWING:
                if (++windowSwings > 150) {
                    return true;
                }
                break;
            case ATTACK:
                if (p.id == entityId) {
                    bad("kendine vurma");
                    return true;
                }
                break;
            default:
                break;
        }
        push(p);
        return false;
    }

    private void bad(String detail) {
        Pkt b = new Pkt(Type.BAD);
        b.name = detail;
        push(b);
    }

    private static boolean finite(double v) {
        return !Double.isNaN(v) && !Double.isInfinite(v);
    }

    /** Bizim gonderdigimiz bir islemin cevabiysa isler ve sunucuya iletmez. */
    private boolean acknowledge(Pkt p, long now) {
        boolean found = false;
        for (long[] w : waiting) {
            if (w[1] == p.id) {
                found = true;
                break;
            }
        }
        if (!found) {
            return false;
        }
        answered = true;
        deaf = false;
        int skipped = 0;
        while (!waiting.isEmpty()) {
            long[] w = waiting.poll();
            acked = (int) w[0];
            clock = w[2];
            if (w[1] == p.id) {
                p.latency = (now - w[2]) / 1.0E6;
                break;
            }
            skipped++;
        }
        long[] next = waiting.peek();
        oldestWaiting = next == null ? 0 : next[2];
        p.id = acked;
        p.slot = skipped;
        p.clock = clock;
        push(p);
        return true;
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        boolean after = false;
        try {
            after = outbound(ctx, msg);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            errors.accept(e);
        }
        super.write(ctx, msg, promise);
        if (after) {
            ping(ctx, false);
        }
    }

    private boolean outbound(ChannelHandlerContext ctx, Object msg) throws ReflectiveOperationException {
        if (msg.getClass().getSimpleName().equals("ClientboundBundlePacket")) {
            boolean after = false;
            for (Object inner : PacketReader.bundle(msg)) {
                after |= outbound(ctx, inner);
            }
            return after;
        }
        Pkt p = PacketReader.read(msg);
        if (p == null) {
            return false;
        }
        switch (p.type) {
            case O_VELOCITY:
                if (p.id != entityId) {
                    return false;
                }
                ping(ctx, false);
                push(p);
                return true;
            case O_EXPLOSION:
                if (p.x == 0 && p.y == 0 && p.z == 0) {
                    return false;
                }
                ping(ctx, false);
                push(p);
                return true;
            case O_ENTITY_MOVE:
            case O_ENTITY_POS:
                if (PLAYERS.contains(p.id) && p.id != entityId) {
                    push(p);
                }
                return false;
            case O_POSITION:
            case O_LOOK:
            case O_BLOCK:
            case O_BLOCKS:
                push(p);
                return false;
            default:
                return false;
        }
    }
}
