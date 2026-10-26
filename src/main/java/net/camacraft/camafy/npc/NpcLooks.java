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
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Living entities every client is shown as a player: a combat body ({@code combat.CombatBodies}) or a player NPC of
 * Camafy NPCs. For each client that starts seeing such an entity its spawn is replaced by an unlisted player-list entry
 * (the entity's own UUID as the profile's, the {@link Look}'s name and a skin's signed {@code textures}) and a player
 * spawned under the entity's id and UUID. Moves, turns, equipment and hurts of the entity then apply to that player on the
 * client as they come, and so does anything another mod sends for the entity by its UUID (Gravity Unbound's gravity frame:
 * until 0.1.52 the player had a made-up UUID and never turned with the field it fell along). Its entity data is cut
 * to what every living entity shares (a player has other fields past it; a mismatched one would throw on the client),
 * plus the player's skin layers. Leaving a client's view takes the list entry away again. Wholly on the server, through
 * vanilla packets: a client needs nothing for it. Called from {@code mixin.npc.ServerEntityNpcMixin}.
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
    }

    /** A fixed look. */
    public record Fixed(UUID profileId, String profileName, String skinValue, String skinSignature) implements Look {
    }

    private static final Map<UUID, Look> PLAYERS = new ConcurrentHashMap<>();

    private NpcLooks() {}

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

    /** The pairing packets for a client that starts seeing {@code entity}: a shown entity's turned into a player's. */
    public static Consumer<Packet<ClientGamePacketListener>> wrapPairing(Entity entity, Consumer<Packet<ClientGamePacketListener>> consumer) {
        Look look = of(entity);
        if (look == null) return consumer;
        return packet -> {
            if (packet instanceof ClientboundAddEntityPacket add && add.getId() == entity.getId()) {
                consumer.accept(playerInfo(entity, look));
                consumer.accept(addPlayer(entity));
                consumer.accept(new ClientboundRotateHeadPacket(entity, (byte) Mth.floor(entity.getYHeadRot() * 256f / 360f)));
                consumer.accept(new ClientboundSetEntityDataPacket(entity.getId(), List.of(skinLayers())));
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
        Look look = of(entity);
        if (look != null) player.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(entity.getUUID())));
    }

    private static ClientboundSetEntityDataPacket cut(ClientboundSetEntityDataPacket data) {
        int last = LivingEntityNpcAccessor.camafy$sleepingPos().getId();
        List<SynchedEntityData.DataValue<?>> kept = new ArrayList<>();
        for (SynchedEntityData.DataValue<?> v : data.packedItems()) if (v.id() <= last) kept.add(v);
        return new ClientboundSetEntityDataPacket(data.id(), kept);
    }

    private static SynchedEntityData.DataValue<Byte> skinLayers() {
        return new SynchedEntityData.DataValue<>(PlayerNpcAccessor.camafy$skinLayers().getId(), EntityDataSerializers.BYTE, (byte) 0x7F);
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
