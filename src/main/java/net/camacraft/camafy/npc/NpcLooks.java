package net.camacraft.camafy.npc;

import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import io.netty.buffer.Unpooled;
import net.camacraft.camafy.mixin.npc.ChunkMapNpcAccessor;
import net.camacraft.camafy.mixin.npc.LivingEntityNpcAccessor;
import net.camacraft.camafy.mixin.npc.PlayerNpcAccessor;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundAddPlayerPacket;
import net.minecraft.network.protocol.game.ClientboundPingPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Living entities every client is shown as a player: a combat body ({@code combat.CombatBodies}) or a player NPC of
 * Camafy NPCs. For each client that starts seeing such an entity its spawn is replaced by an unlisted player-list entry
 * (the entity's own UUID as the profile's, the {@link Look}'s name and a skin's signed {@code textures}) and a player
 * spawned under the entity's id and UUID. Moves, turns, equipment and hurts of the entity then apply to that player on the
 * client as they come, and so does anything another mod sends for the entity by its UUID (Gravity Unbound's gravity frame:
 * until 0.1.52 the player had a made-up UUID and never turned with the field it fell along). Its entity data is cut
 * to what every living entity shares (a player has other fields past it; a mismatched one would throw on the client),
 * plus the player's skin layers. Wholly on the server, through vanilla packets: a client needs nothing for it. Called from
 * {@code mixin.npc.ServerEntityNpcMixin}.
 * <p>
 * Since 0.1.66 the list entry doesn't stay ({@code npcLooks.hiddenFromPlayerList}): every entry a client holds counts as
 * an online player, so the entity's name came up in chat's tab completion ({@code ClientSuggestionProvider} lists every
 * entry, listed or not) and Forge's {@code ForgeGui.renderPlayerList} opened the tab list in single player (it counts
 * every entry where vanilla's {@code Gui} counts the listed ones). The client needs the entry only to make the player
 * ({@code handleAddPlayer}), and its player keeps the entry it found the first time it looked it up
 * ({@code AbstractClientPlayer.getPlayerInfo}, at the latest on its first tick): skin, model and game mode come from that
 * copy for good. So a ping follows each pairing, and a second after the client's answer (it has handled the pairing and
 * gone on to tick) the entry is taken out of its list again, as Citizens does on Bukkit servers. A client lagging behind
 * answers late and keeps the entry until then; one that never answers loses it after a minute. A Camafy client takes the
 * entry out itself right after making the player (the entry carries the {@link #MARKER} property;
 * {@code client.npc.NpcListEntries}). Leaving a client's view takes any entry still there away as before.
 * @since 0.1.51
 */
public final class NpcLooks {
    /** What an entity is drawn as: a name and a skin ("" for the default one). */
    public interface Look {
        /** Unused since 0.1.52: the client's player carries the entity's own UUID, so what other mods send for the entity by UUID reaches it. */
        UUID profileId();

        /** 16 characters at most (the protocol's limit). */
        String profileName();

        /** Mojang's signed {@code textures} value, or "". */
        String skinValue();

        /** Its signature ("" if none: clients then draw the default skin). */
        String skinSignature();

        /**
         * The skin's parts to draw, as a player's own customisation byte ({@code PlayerModelPart} masks: cape 1, jacket 2,
         * left sleeve 4, right sleeve 8, left trousers 16, right trousers 32, hat 64): every part unless the look says
         * otherwise. A changed answer reaches clients through {@link #partsChanged}. @since 0.1.143
         */
        default int skinParts() {
            return ALL_PARTS;
        }
    }

    /** Every skin part ({@link Look#skinParts}). @since 0.1.143 */
    public static final int ALL_PARTS = 0x7F;
    /** The cape's part bit: without it a player NPC's cape (and the cape pattern of its elytra) isn't drawn. @since 0.1.143 */
    public static final int CAPE_PART = 0x01;

    /** A fixed look. */
    public record Fixed(UUID profileId, String profileName, String skinValue, String skinSignature) implements Look {
    }

    private static final Map<UUID, Look> PLAYERS = new ConcurrentHashMap<>();

    /**
     * The profile property (value {@code "1"}, unsigned) on a shown entity's list entry while {@code hiddenFromPlayerList}
     * is on: a Camafy client takes such an entry out of its list right after making the player. Clients ignore properties
     * they don't know (a skin is read from {@code textures} alone). @since 0.1.66
     */
    public static final String MARKER = "camafy:npc";
    /** The ping ids this asks with: "CN" in the high half, a counter in the low (other mods' pings are let alone). */
    private static final int PING_MARK = 0x434E0000;
    private static final AtomicInteger PINGS = new AtomicInteger();
    /** The list entries clients hold for shown entities, by the ping sent after their pairing. */
    private static final Map<Integer, ListEntry> ENTRIES = new ConcurrentHashMap<>();
    /** How long after the client's answer its entry is taken out (it has ticked the new player by then). */
    private static final long AFTER_ANSWER_NANOS = 1_000_000_000L;
    /** How long an unanswered entry stays before it is taken out anyway. */
    private static final long UNANSWERED_NANOS = 60_000_000_000L;
    /** For tests (set by reflection): false times the removal from the pairing, answered or not (a fixed delay's flaw). */
    static volatile boolean waitForAnswer = true;

    /** A client's list entry for a shown entity, waiting to be taken out. */
    private static final class ListEntry {
        final ServerGamePacketListenerImpl connection;
        final UUID uuid;
        final int entityId;
        final long sent = System.nanoTime();
        volatile long answered;

        ListEntry(ServerGamePacketListenerImpl connection, UUID uuid, int entityId) {
            this.connection = connection;
            this.uuid = uuid;
            this.entityId = entityId;
        }
    }

    private NpcLooks() {}

    /** Takes clients' list entries out when due. Called once from Camafy's constructor. @since 0.1.66 */
    public static void init(IEventBus forge) {
        forge.addListener(NpcLooks::onServerTick);
        forge.addListener(NpcLooks::onLoggedOut);
    }

    /**
     * Draws {@code entity} as {@code look} for every client that starts seeing it from now on (call before it is added to
     * the world, and again each time it loads). A look that changes later is shown with {@link #reshow}.
     */
    public static void show(Entity entity, Look look) {
        PLAYERS.put(entity.getUUID(), look);
    }

    /** Forgets {@code entity} (it left the world). */
    public static void forget(Entity entity) {
        PLAYERS.remove(entity.getUUID());
    }

    public static boolean shown(Entity entity) {
        return PLAYERS.containsKey(entity.getUUID());
    }

    @Nullable
    private static Look of(Entity entity) {
        return PLAYERS.get(entity.getUUID());
    }

    /** The player name a shown entity is drawn with (its look's profile name), or null for an entity not shown. */
    @Nullable
    public static String profileName(Entity entity) {
        Look look = of(entity);
        return look == null ? null : look.profileName();
    }

    /** The pairing packets for a client that starts seeing {@code entity}: a shown entity's turned into a player's. */
    public static Consumer<Packet<ClientGamePacketListener>> wrapPairing(Entity entity, Consumer<Packet<ClientGamePacketListener>> consumer) {
        Look look = of(entity);
        if (look == null) return consumer;
        return packet -> {
            if (packet instanceof ClientboundAddEntityPacket add && add.getId() == entity.getId()) {
                consumer.accept(playerInfo(entity, look));
                consumer.accept(addPlayer(entity));
                consumer.accept(new ClientboundRotateHeadPacket(entity, (byte) Mth.floor(entity.getYHeadRot() * 256f / 360f)));
                consumer.accept(new ClientboundSetEntityDataPacket(entity.getId(), List.of(skinLayers(look))));
            } else if (packet instanceof ClientboundSetEntityDataPacket data && data.id() == entity.getId()) {
                consumer.accept(cut(data));
            } else {
                consumer.accept(packet);
            }
        };
    }

    /** A broadcast of {@code entity}'s changes: a shown entity's data goes out cut. True when it was sent here. */
    public static boolean broadcast(Entity entity, Packet<?> packet, Consumer<Packet<?>> broadcast) {
        if (!(packet instanceof ClientboundSetEntityDataPacket data) || data.id() != entity.getId() || of(entity) == null) return false;
        ClientboundSetEntityDataPacket cut = cut(data);
        if (!cut.packedItems().isEmpty()) broadcast.accept(cut);
        return true;
    }

    /**
     * Shows a changed look (a new skin, a new name) to every client that sees {@code entity}: its player goes and comes
     * back under the same entity id, with a new list entry, so nothing that holds the id (a click on its way) loses it.
     */
    public static void reshow(Entity entity) {
        reshow(entity, () -> {});
    }

    /**
     * {@link #reshow}, running {@code between} after the old player has gone and before the new one comes: a look whose
     * profile id changes is put in there ({@link #show}), so the old list entry is the one taken away.
     */
    public static void reshow(Entity entity, Runnable between) {
        if (!(entity.level() instanceof ServerLevel level)) {
            between.run();
            return;
        }
        ChunkMapNpcAccessor map = (ChunkMapNpcAccessor) level.getChunkSource().chunkMap;
        boolean tracked = map.camafy$trackedEntities().containsKey(entity.getId());
        if (tracked) map.camafy$untrack(entity);
        between.run();
        if (tracked) map.camafy$track(entity);
    }

    /** A client stops seeing {@code entity}: a shown entity's list entry goes too. */
    public static void unpaired(Entity entity, ServerPlayer player) {
        drop(player.connection, entity.getId());
        Look look = of(entity);
        if (look != null) player.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(entity.getUUID())));
    }

    /**
     * A client has been sent {@code entity}'s pairing (called after the bundle went out): a shown entity's list entry is
     * timed from the answer to a ping sent now, which the client gives once it has handled what came before it.
     * @since 0.1.66
     */
    public static void paired(Entity entity, ServerPlayer player) {
        if (of(entity) == null || player.connection == null || !NpcLooksConfig.hiddenFromPlayerList()) return;
        drop(player.connection, entity.getId());
        int ping = PING_MARK | (PINGS.getAndIncrement() & 0xFFFF);
        ENTRIES.put(ping, new ListEntry(player.connection, entity.getUUID(), entity.getId()));
        player.connection.send(new ClientboundPingPacket(ping));
    }

    /**
     * A client's pong (on the network thread, from {@code mixin.npc.ServerGamePacketListenerNpcPongMixin}): one of ours
     * starts its entry's last second.
     * @since 0.1.66
     */
    public static void answered(ServerGamePacketListenerImpl connection, int id) {
        if ((id & 0xFFFF0000) != PING_MARK) return;
        ListEntry entry = ENTRIES.get(id);
        if (entry != null && entry.connection == connection && entry.answered == 0L) entry.answered = System.nanoTime();
    }

    /** How many list entries wait to be taken out (for tests). @since 0.1.66 */
    public static int waitingListEntries() {
        return ENTRIES.size();
    }

    private static void drop(ServerGamePacketListenerImpl connection, int entityId) {
        if (ENTRIES.isEmpty()) return;
        ENTRIES.values().removeIf(e -> e.connection == connection && e.entityId == entityId);
    }

    private static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || ENTRIES.isEmpty()) return;
        long now = System.nanoTime();
        Iterator<ListEntry> it = ENTRIES.values().iterator();
        while (it.hasNext()) {
            ListEntry entry = it.next();
            ServerPlayer player = entry.connection.player;
            if (player == null || player.hasDisconnected()) {
                it.remove();
                continue;
            }
            long answered = entry.answered;
            boolean due = waitForAnswer
                    ? (answered != 0L ? now - answered >= AFTER_ANSWER_NANOS : now - entry.sent >= UNANSWERED_NANOS)
                    : now - entry.sent >= AFTER_ANSWER_NANOS;
            if (!due) continue;
            it.remove();
            entry.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(entry.uuid)));
        }
    }

    private static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (ENTRIES.isEmpty() || !(event.getEntity() instanceof ServerPlayer player)) return;
        ENTRIES.values().removeIf(e -> e.connection == player.connection);
    }

    private static ClientboundSetEntityDataPacket cut(ClientboundSetEntityDataPacket data) {
        int last = LivingEntityNpcAccessor.camafy$sleepingPos().getId();
        List<SynchedEntityData.DataValue<?>> kept = new ArrayList<>();
        for (SynchedEntityData.DataValue<?> v : data.packedItems()) if (v.id() <= last) kept.add(v);
        return new ClientboundSetEntityDataPacket(data.id(), kept);
    }

    private static SynchedEntityData.DataValue<Byte> skinLayers(Look look) {
        return new SynchedEntityData.DataValue<>(PlayerNpcAccessor.camafy$skinLayers().getId(), EntityDataSerializers.BYTE, (byte) (look.skinParts() & ALL_PARTS));
    }

    /**
     * The look's {@link Look#skinParts} changed (a cape switched off): every client that sees {@code entity} is sent the
     * player's customisation byte anew, on the same player. Nothing for an entity not shown or not in a server world.
     * @since 0.1.143
     */
    public static void partsChanged(Entity entity) {
        Look look = of(entity);
        if (look == null || !(entity.level() instanceof ServerLevel level)) return;
        level.getChunkSource().broadcast(entity, new ClientboundSetEntityDataPacket(entity.getId(), List.of(skinLayers(look))));
    }

    private static ClientboundPlayerInfoUpdatePacket playerInfo(Entity entity, Look look) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeEnumSet(EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER), ClientboundPlayerInfoUpdatePacket.Action.class);
        buf.writeVarInt(1);
        buf.writeUUID(entity.getUUID());
        String name = look.profileName();
        buf.writeUtf(name.length() > 16 ? name.substring(0, 16) : name, 16);
        PropertyMap properties = new PropertyMap();
        if (!look.skinValue().isEmpty()) {
            properties.put("textures", new Property("textures", look.skinValue(), look.skinSignature().isEmpty() ? null : look.skinSignature()));
        }
        if (NpcLooksConfig.hiddenFromPlayerList()) properties.put(MARKER, new Property(MARKER, "1"));
        buf.writeGameProfileProperties(properties);
        return new ClientboundPlayerInfoUpdatePacket(buf);
    }

    private static ClientboundAddPlayerPacket addPlayer(Entity entity) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeVarInt(entity.getId());
        buf.writeUUID(entity.getUUID());
        buf.writeDouble(entity.getX());
        buf.writeDouble(entity.getY());
        buf.writeDouble(entity.getZ());
        buf.writeByte((byte) Mth.floor(entity.getYRot() * 256f / 360f));
        buf.writeByte((byte) Mth.floor(entity.getXRot() * 256f / 360f));
        return new ClientboundAddPlayerPacket(buf);
    }
}
