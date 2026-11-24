package net.camacraft.camafy.compat.dimdoors;

import net.camacraft.camafy.patch.Patches;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Dimensional Doors' clientbound packets sent from a dedicated server (0.1.115, patch {@code dimdoors_packet_direction};
 * the mixin {@code mixin.dimdoors.ServerPacketHandlerClientboundMixin} calls {@link #registerClientbound}).
 *
 * <p>Dimensional Doors 5.4.4 talks through one Architectury {@code NetworkChannel} ({@code DimensionalDoors.NETWORK},
 * {@code dimdoors:server}). A channel can only send a message class it has an entry for in its {@code encoders} map,
 * and an entry is made by {@code NetworkChannel.register}. Dimensional Doors registers its two serverbound packets in
 * {@code ServerPacketHandler.init()} (its mod construction, both sides) but its five clientbound ones only in
 * {@code ClientPacketHandler.init()}, which runs in the client's setup. On a dedicated server the channel never learns
 * them, so every send of one ends in {@code NetworkChannel.toPacket}'s {@code requireNonNull}: "Unknown message type!",
 * caught and logged as an error by {@code ServerPacketHandler.sendPacket}, and the packet is never sent. A Monolith that
 * targets a player in Limbo sends its aggro packet every tick (4,117 error lines in one session of the owner's server),
 * and players there never saw the Monoliths' particles, the pockets' synced addons, Limbo's decay cracks or the slot
 * updates of Dimensional Doors' items. In single player the client's registrations are in the same JVM and the same
 * static channel, so the integrated server sends them and nothing shows.
 *
 * <p>On a dedicated server, at the end of {@code ServerPacketHandler.init()}, this puts an entry for each clientbound
 * class the channel lacks into its map, as {@code register} would, with the packet's own {@code write} as the encoder
 * and the id {@code register} gives it on the client ({@code <channel>/<name UUID of the class name>}), checked first
 * against the id of a serverbound packet the channel already has (a different scheme in a later Architectury leaves it
 * all alone). It registers <b>no receiver</b>: {@code register} would also make the server take the clientbound packet
 * from a client and run its consumer, which calls the client-only {@code ClientPacketHandler}. A class the channel
 * already knows is left as it is. By reflection; nothing of Dimensional Doors or Architectury is compiled against.
 */
public final class DimDoorsPackets {
    public static final String PATCH = "dimdoors_packet_direction";
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");

    /** Dimensional Doors 5.4's clientbound packets: every one is sent through {@code ServerPacketHandler.sendPacket}. */
    static final String[] CLIENTBOUND = {
            "org.dimdev.dimdoors.network.packet.s2c.MonolithAggroParticlesPacket",
            "org.dimdev.dimdoors.network.packet.s2c.MonolithTeleportParticlesPacket",
            "org.dimdev.dimdoors.network.packet.s2c.SyncPocketAddonsS2CPacket",
            "org.dimdev.dimdoors.network.packet.s2c.PlayerInventorySlotUpdateS2CPacket",
            "org.dimdev.dimdoors.network.packet.s2c.RenderBreakBlockS2CPacket"};
    /** A serverbound packet Dimensional Doors registers on both sides: its entry's id proves the id scheme. */
    private static final String PROBE = "org.dimdev.dimdoors.network.packet.c2s.NetworkHandlerInitializedC2SPacket";

    private static volatile List<String> added = List.of();

    private DimDoorsPackets() {
    }

    /** The clientbound packets this run made sendable (empty off a dedicated server or with the patch off). */
    public static List<String> added() {
        return added;
    }

    /** Whether the patch is on in this run (its older switch {@code -Dcamafy.dimdoorsPackets=false} turns it off). */
    public static boolean enabled() {
        return Patches.isOn(PATCH) && !"false".equals(System.getProperty("camafy.dimdoorsPackets"));
    }

    /** Called at the end of Dimensional Doors' {@code ServerPacketHandler.init()}, on its construction thread. */
    public static void registerClientbound() {
        if (!FMLEnvironment.dist.isDedicatedServer() || !enabled()) return;
        try {
            Class<?> mod = Class.forName("org.dimdev.dimdoors.DimensionalDoors");
            ClassLoader dimDoors = mod.getClassLoader();
            Object channel = mod.getField("NETWORK").get(null);
            Class<?> channelClass = channel.getClass();
            Field encodersField = channelClass.getDeclaredField("encoders");
            Field idField = channelClass.getDeclaredField("id");
            encodersField.setAccessible(true);
            idField.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<Class<?>, Object> encoders = (Map<Class<?>, Object>) encodersField.get(channel);
            ResourceLocation channelId = (ResourceLocation) idField.get(channel);
            Class<?> infoClass = Class.forName(channelClass.getName() + "$MessageInfo", false, channelClass.getClassLoader());
            Constructor<?> makeInfo = infoClass.getDeclaredConstructor(ResourceLocation.class, BiConsumer.class, Function.class, BiConsumer.class);
            makeInfo.setAccessible(true);
            Method packetIdOf = infoClass.getDeclaredMethod("packetId");
            packetIdOf.setAccessible(true);

            Object probe = encoders.get(Class.forName(PROBE, false, dimDoors));
            if (probe == null || !idOf(channelId, PROBE).equals(packetIdOf.invoke(probe))) {
                LOGGER.warn("[Camafy] Dimensional Doors' channel {} names its packets differently from the scheme {} was written for: its clientbound packets are left as they are",
                        channelId, PATCH);
                return;
            }
            List<String> done = new ArrayList<>();
            for (String name : CLIENTBOUND) {
                Class<?> type;
                try {
                    type = Class.forName(name, false, dimDoors);
                } catch (ClassNotFoundException e) {
                    LOGGER.warn("[Camafy] Dimensional Doors has no {} any more ({} leaves it out)", name, PATCH);
                    continue;
                }
                if (encoders.containsKey(type)) continue;
                MethodHandle write = MethodHandles.publicLookup()
                        .findVirtual(type, "write", MethodType.methodType(FriendlyByteBuf.class, FriendlyByteBuf.class))
                        .asType(MethodType.methodType(void.class, Object.class, FriendlyByteBuf.class));
                MethodHandle read = MethodHandles.publicLookup()
                        .findConstructor(type, MethodType.methodType(void.class, FriendlyByteBuf.class))
                        .asType(MethodType.methodType(Object.class, FriendlyByteBuf.class));
                BiConsumer<Object, FriendlyByteBuf> encoder = (message, buf) -> {
                    try {
                        write.invokeExact(message, buf);
                    } catch (RuntimeException | Error e) {
                        throw e;
                    } catch (Throwable t) {
                        throw new IllegalStateException(t);
                    }
                };
                // never asked on the server: no receiver is registered for a clientbound packet
                Function<FriendlyByteBuf, Object> decoder = buf -> {
                    try {
                        return (Object) read.invokeExact(buf);
                    } catch (RuntimeException | Error e) {
                        throw e;
                    } catch (Throwable t) {
                        throw new IllegalStateException(t);
                    }
                };
                BiConsumer<Object, Supplier<?>> consumer = (message, context) -> {
                };
                encoders.put(type, makeInfo.newInstance(idOf(channelId, name), encoder, decoder, consumer));
                done.add(type.getSimpleName());
            }
            added = List.copyOf(done);
            LOGGER.info("[Camafy] Dimensional Doors: {} clientbound packet(s) made sendable from this dedicated server (patch {}): {}",
                    done.size(), PATCH, String.join(", ", done));
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOGGER.warn("[Camafy] Dimensional Doors' clientbound packets could not be made sendable ({}): {}", PATCH, e.toString());
        }
    }

    /** The id Architectury's {@code NetworkChannel.register} gives a message class on this channel. */
    static ResourceLocation idOf(ResourceLocation channelId, String className) {
        String hash = UUID.nameUUIDFromBytes(className.getBytes(StandardCharsets.UTF_8)).toString().replace("-", "");
        return new ResourceLocation(channelId + "/" + hash);
    }
}
