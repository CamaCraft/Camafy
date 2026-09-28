package net.camacraft.camafy.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A mod's network channel, with the rules every one of them needs baked in:
 * <ul>
 *   <li>Every message is registered with the direction it may travel. One arriving the wrong
 *   way is dropped before its handler runs, so a modified client can't push a client-bound
 *   message at a server (or at an integrated-server host).</li>
 *   <li>Send helpers whose names say exactly who receives the message.</li>
 *   <li>Sends from the wrong side are ignored instead of crashing.</li>
 * </ul>
 * Usage:
 * <pre>{@code
 * public static final CamafyChannel NET = CamafyChannel.create(id("main"), "3");
 * NET.serverbound(ThrowMessage.class, ThrowMessage::encode, ThrowMessage::decode, ThrowMessage::handle);
 * NET.clientbound(SyncMessage.class, SyncMessage::encode, SyncMessage::decode, SyncMessage::handle);
 * NET.toTrackingAndSelf(player, new SyncMessage(...));
 * }</pre>
 * Handlers should go through {@link Packets} so they always run on the main thread and are
 * marked handled.
 */
public final class CamafyChannel {
    private final SimpleChannel channel;
    private int nextId;

    private CamafyChannel(SimpleChannel channel) {
        this.channel = channel;
    }

    /**
     * A channel both sides must have, at exactly this protocol version. Bump the version whenever
     * any message's wire format changes, so mismatched jars fail at login instead of mid-game.
     */
    public static CamafyChannel create(ResourceLocation name, String protocolVersion) {
        return new CamafyChannel(NetworkRegistry.newSimpleChannel(name,
                () -> protocolVersion, protocolVersion::equals, protocolVersion::equals));
    }

    /**
     * A channel for a mod that must also accept clients without it (a server-side mod vanilla
     * players can join). Clients lacking the channel are allowed; the mod must then not send
     * them anything, which {@link #hasChannel(ServerPlayer)} checks.
     */
    public static CamafyChannel createOptionalOnClient(ResourceLocation name, String protocolVersion) {
        // Forge tests clientAcceptedVersions on the client (against the server's version) and
        // serverAcceptedVersions on the server (against the client's): it is the server that must
        // accept a client without the channel.
        return new CamafyChannel(NetworkRegistry.newSimpleChannel(name,
                () -> protocolVersion,
                protocolVersion::equals,
                NetworkRegistry.acceptMissingOr(protocolVersion)));
    }

    /**
     * A channel neither side has to have: clients without it may join (vanilla clients of a server
     * running a server-only mod), and clients with it may join servers without it. Send only to
     * players that have it ({@link #hasChannel(ServerPlayer)}). Camafy's weather channel is one.
     */
    public static CamafyChannel createOptional(ResourceLocation name, String protocolVersion) {
        return new CamafyChannel(NetworkRegistry.newSimpleChannel(name,
                () -> protocolVersion,
                NetworkRegistry.acceptMissingOr(protocolVersion),
                NetworkRegistry.acceptMissingOr(protocolVersion)));
    }

    /** The underlying Forge channel, for anything not covered here. */
    public SimpleChannel raw() {
        return channel;
    }

    /** Registers a message only a client may send (it runs on the server). */
    public <M> CamafyChannel serverbound(Class<M> type, BiConsumer<M, FriendlyByteBuf> encoder,
                                         Function<FriendlyByteBuf, M> decoder,
                                         BiConsumer<M, Supplier<NetworkEvent.Context>> handler) {
        channel.registerMessage(nextId++, type, encoder, decoder, handler, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        return this;
    }

    /** Registers a message only the server may send (it runs on the client). */
    public <M> CamafyChannel clientbound(Class<M> type, BiConsumer<M, FriendlyByteBuf> encoder,
                                         Function<FriendlyByteBuf, M> decoder,
                                         BiConsumer<M, Supplier<NetworkEvent.Context>> handler) {
        channel.registerMessage(nextId++, type, encoder, decoder, handler, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        return this;
    }

    /**
     * Whether the player's client has this channel (always true unless created optional). False for a
     * player with no network connection (a fake player some mod put in the level's player list).
     */
    public boolean hasChannel(ServerPlayer player) {
        if (player instanceof net.minecraftforge.common.util.FakePlayer) return false;
        if (player.connection == null || player.connection.connection == null
                || player.connection.connection.channel() == null) return false;
        return channel.isRemotePresent(player.connection.connection);
    }

    public void toServer(Object message) {
        channel.sendToServer(message);
    }

    public void toPlayer(ServerPlayer player, Object message) {
        channel.send(PacketDistributor.PLAYER.with(() -> player), message);
    }

    /** Every player tracking {@code entity}, NOT the entity itself. Ignored on the client. */
    public void toTracking(Entity entity, Object message) {
        if (entity.level().isClientSide()) return;
        channel.send(PacketDistributor.TRACKING_ENTITY.with(() -> entity), message);
    }

    /** Every player tracking {@code entity}, and the entity too if it is a player. Ignored on the client. */
    public void toTrackingAndSelf(Entity entity, Object message) {
        if (entity.level().isClientSide()) return;
        channel.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> entity), message);
    }

    /** Every player with this chunk loaded. */
    public void toTrackingChunk(LevelChunk chunk, Object message) {
        if (chunk.getLevel().isClientSide()) return;
        channel.send(PacketDistributor.TRACKING_CHUNK.with(() -> chunk), message);
    }

    /** Every player in {@code level}'s dimension. Ignored on the client. */
    public void toLevel(Level level, Object message) {
        if (!(level instanceof ServerLevel server)) return;
        channel.send(PacketDistributor.DIMENSION.with(server::dimension), message);
    }

    /** Every connected player. */
    public void toAll(Object message) {
        channel.send(PacketDistributor.ALL.noArg(), message);
    }
}
