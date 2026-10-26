package net.camacraft.camafy.combat;

import net.camacraft.camafy.npc.NpcLooks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Camafy's own combat bodies, for servers without an NPC mod: an armor stand (arms, no base plate, no gravity) that every
 * client is shown as the player ({@link NpcLooks}), with a text display carrying the label over it. Its hits go through
 * {@code mixin.combat.ArmorStandCombatBodyMixin}; a stand that loads from its chunk is shown as the player again by
 * {@link CombatBodies}, and one (or a label) whose body is gone is turned away.
 * @since 0.1.51
 */
final class StandBodies implements BodyCarrier {
    static final StandBodies INSTANCE = new StandBodies();
    /** The label's tag ({@code @e[tag=camafy_combat_body_label]}). */
    static final String LABEL_TAG = "camafy_combat_body_label";
    private static final String LABEL = "camafy:combatBodyLabel";

    private StandBodies() {}

    @Nullable
    @Override
    public LivingEntity spawn(ServerPlayer player, NpcLooks.Look look, String label) {
        ServerLevel level = player.serverLevel();
        ArmorStand stand = new ArmorStand(EntityType.ARMOR_STAND, level);
        stand.setShowArms(true);
        stand.setNoBasePlate(true);
        stand.setNoGravity(true);
        stand.moveTo(player.getX(), player.getY(), player.getZ(), player.getYRot(), 0f);
        stand.setYHeadRot(player.getYRot());
        stand.yBodyRot = player.getYRot();
        stand.setCustomName(Component.literal(player.getGameProfile().getName())); // its death message names the player
        NpcLooks.show(stand, look);
        if (!level.addFreshEntity(stand)) {
            NpcLooks.forget(stand);
            return null;
        }
        CompoundTag t = new CompoundTag();
        t.putString("id", "minecraft:text_display");
        t.putString("text", Component.Serializer.toJson(Component.literal(label)));
        t.putString("billboard", "center");
        Entity text = EntityType.loadEntityRecursive(t, level, en -> {
            en.moveTo(player.getX(), player.getY() + 2.6, player.getZ(), 0f, 0f); // over the player's own name
            return en;
        });
        if (text != null) {
            text.addTag(LABEL_TAG);
            text.getPersistentData().putUUID(CombatBodies.OWNER, player.getUUID());
            stand.getPersistentData().putUUID(LABEL, text.getUUID());
            level.addFreshEntity(text);
        }
        return stand;
    }

    @Override
    public void remove(MinecraftServer server, ResourceKey<Level> dimension, UUID entity) {
        ServerLevel level = server.getLevel(dimension);
        Entity stand = level == null ? null : level.getEntity(entity);
        if (stand == null) return; // in an unloaded chunk: turned away when it loads
        if (stand.getPersistentData().hasUUID(LABEL)) {
            Entity text = level.getEntity(stand.getPersistentData().getUUID(LABEL));
            if (text != null) text.discard();
        }
        stand.discard();
    }
}
