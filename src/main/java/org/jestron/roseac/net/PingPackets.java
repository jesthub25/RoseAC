package org.jestron.roseac.net;

import java.lang.reflect.Constructor;

/** Gecikme olcumu icin istemciye gonderilen, cevabi zorunlu paketleri uretir. */
final class PingPackets {

    private static final Constructor<?> PING;
    private static final Constructor<?> TRANSACTION;

    static {
        Constructor<?> ping = null, tx = null;
        for (String n : new String[]{"net.minecraft.network.protocol.common.ClientboundPingPacket",
                "net.minecraft.network.protocol.game.ClientboundPingPacket"}) {
            try {
                ping = Class.forName(n).getConstructor(int.class);
                break;
            } catch (ReflectiveOperationException ignored) {
                // Diger paket yolu denenir
            }
        }
        if (ping == null) {
            for (String v : new String[]{"v1_16_R3", "v1_16_R2", "v1_16_R1"}) {
                try {
                    tx = Class.forName("net.minecraft.server." + v + ".PacketPlayOutTransaction").getConstructor(int.class, short.class, boolean.class);
                    break;
                } catch (ReflectiveOperationException ignored) {
                    // Diger surum denenir
                }
            }
        }
        PING = ping;
        TRANSACTION = tx;
    }

    private PingPackets() {
    }

    static boolean available() {
        return PING != null || TRANSACTION != null;
    }

    /**
     * Siradaki islem icin istemcinin geri gonderecegi kimlik. 16 bite sigar: ViaBackwards eski istemcilerde yalnizca bu
     * araliktaki kimlikleri tasiyabilir.
     */
    static int id(int seq) {
        return -(seq % 30000) - 1000;
    }

    static Object create(int id) throws ReflectiveOperationException {
        return PING != null ? PING.newInstance(id) : TRANSACTION.newInstance(0, (short) id, false);
    }
}
