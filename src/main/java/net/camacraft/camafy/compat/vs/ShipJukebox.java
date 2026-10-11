package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.RecordItem;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Supplier;

/**
 * A jukebox that becomes part of a Valkyrien Skies ship while it plays ({@code valkyrienSkies.jukeboxesFollowShips}).
 * The owner's report: "When I put a disc in a jukebox and then turn that jukebox into a ship while the music is playing,
 * the music keeps playing from the position the static jukebox was at before being turned into a ship, and I can't
 * stop it until it ends on its own."
 *
 * <p><b>Cause.</b> A client plays a disc where the server's "record started" event put it, keyed by that block
 * position, and stops it only on a "record stopped" event for the same position. Valkyrien Skies moves an assembled
 * block into the shipyard and empties the world cell directly, without the jukebox's own removal (which would pop
 * the disc out and send "stopped"): the song went on at the old place, and taking the disc out of the jukebox on the
 * ship sent "stopped" for its shipyard position, where nothing played.
 *
 * <p><b>Fix.</b> Two halves. The client stops a disc whose block has gone ({@code ShipJukeboxClient}: its position
 * loaded and air, or in a shipyard no ship holds any more). The server, the first tick a playing jukebox in a shipyard
 * ticks for anyone (just assembled, or its ship come back into a player's range), sends the players watching that
 * ship chunk the disc and how far into it the jukebox is ({@code camafy:jukebox}, optional on both sides); their
 * client plays it from that point in the song, at the jukebox as it moves with the ship, keyed by its shipyard position
 * so that taking the disc out (or the song ending) stops it. A client without Camafy is sent the vanilla "record
 * started" for the shipyard position instead (Valkyrien Skies makes that follow the ship): it hears the song from the
 * start. A disc put into a jukebox already on a ship plays as before.
 *
 * @since 0.1.36
 */
public final class ShipJukebox {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("jukebox"), "1");
    /** Ticks a playing shipyard jukebox waits for someone to watch its chunk before giving up its announcement. */
    private static final int WAIT_FOR_WATCHERS = 200;

    /** What the jukebox mixin adds to every jukebox block entity. */
    public interface Playing {
        boolean camafy$announced();

        void camafy$setAnnounced(boolean announced);

        /** Ticks since its disc started. */
        long camafy$elapsedTicks();

        /** Ticks it has waited for a watcher (counted up by the caller). */
        int camafy$waited(int add);
    }

    /** What a client does with a disc to resume (set by Camafy's client half). */
    public interface ClientSink {
        void resume(BlockPos pos, Item disc, long elapsedTicks);
    }

    @Nullable
    private static volatile ClientSink clientSink;
    private static volatile int announced;

    private ShipJukebox() {}

    /** -Dcamafy.jukeboxesFollowShips=false turns it off for a run (the harness's before/after). */
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.jukeboxesFollowShips"));

    public static boolean enabled() {
        return !FORCED_OFF && Ships.available() && CamafyConfig.jukeboxesFollowShips();
    }

    public static void setClientSink(ClientSink sink) {
        clientSink = sink;
    }

    /** Discs resumed on ships so far (for the harness). */
    public static int announcedCount() {
        return announced;
    }

    static void register() {
        NET.clientbound(Resume.class, Resume::encode, Resume::decode, Resume::handle);
    }

    /** Every tick of a jukebox block entity (server and client; acts on the server). */
    public static void tick(Level level, BlockPos pos, JukeboxBlockEntity jukebox) {
        if (level.isClientSide || !(jukebox instanceof Playing playing) || playing.camafy$announced()) return;
        if (!enabled() || !jukebox.isRecordPlaying() || !(level instanceof ServerLevel server) || !Ships.inShipyard(level, pos)) {
            playing.camafy$setAnnounced(true);
            return;
        }
        ItemStack disc = jukebox.getFirstItem();
        long elapsed = Math.max(0L, playing.camafy$elapsedTicks());
        if (!(disc.getItem() instanceof RecordItem record) || elapsed >= record.getLengthInTicks()) {
            playing.camafy$setAnnounced(true);
            return;
        }
        // Valkyrien Skies adds the players watching a ship chunk to this list (its ChunkMap mixin)
        List<ServerPlayer> players = server.getChunkSource().chunkMap.getPlayers(new ChunkPos(pos), false);
        if (players.isEmpty()) {
            if (playing.camafy$waited(1) > WAIT_FOR_WATCHERS) playing.camafy$setAnnounced(true);
            return;
        }
        playing.camafy$setAnnounced(true);
        announced++;
        int id = Item.getId(record);
        for (ServerPlayer player : players) {
            if (NET.hasChannel(player)) {
                NET.toPlayer(player, new Resume(pos.immutable(), id, elapsed));
            } else {
                player.connection.send(new ClientboundLevelEventPacket(1010, pos, id, false));
            }
        }
    }

    /** A disc to play at a jukebox on a ship, from {@code elapsedTicks} into it. */
    public record Resume(BlockPos pos, int disc, long elapsedTicks) {
        static void encode(Resume msg, FriendlyByteBuf buf) {
            buf.writeBlockPos(msg.pos);
            buf.writeVarInt(msg.disc);
            buf.writeVarLong(msg.elapsedTicks);
        }

        static Resume decode(FriendlyByteBuf buf) {
            return new Resume(buf.readBlockPos(), buf.readVarInt(), Math.max(0L, buf.readVarLong()));
        }

        static void handle(Resume msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleEither(ctx, () -> {
                ClientSink sink = clientSink;
                Item item = Item.byId(msg.disc);
                if (sink != null && item instanceof RecordItem) sink.resume(msg.pos, item, msg.elapsedTicks);
            });
        }
    }
}
