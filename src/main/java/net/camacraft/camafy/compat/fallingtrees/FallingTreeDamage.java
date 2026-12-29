package net.camacraft.camafy.compat.fallingtrees;

import com.google.common.collect.MapMaker;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;

/**
 * Whose doing it is when a falling tree hits somebody (patch {@code fallingtrees_damage}). A tree of Falling Trees 1.x hurts
 * what it falls on, and nobody was named for it: a player could drop trees on others where players can't hurt each other. Now
 * it is the player who felled the tree, so the game's own rules, teams, protected zones and minigames decide, and the
 * message names them. What a tree does to that player themself stays an accident. A tree felled by an explosion has nobody.
 *
 * @since 0.1.170
 */
public final class FallingTreeDamage {
    public static final String PATCH = "fallingtrees_damage";
    /** Who felled each falling tree. */
    private static final Map<Entity, UUID> FELLERS = new MapMaker().weakKeys().makeMap();

    private FallingTreeDamage() {}

    public static void felled(@Nullable Object tree, @Nullable Player by) {
        if (by instanceof ServerPlayer && tree instanceof Entity entity && Patches.isOn(PATCH)) FELLERS.put(entity, by.getUUID());
    }

    /** The damage of the tree to somebody, with its feller named. */
    public static DamageSource by(Entity tree, LivingEntity hurt, DamageSource damage) {
        UUID id = Patches.isOn(PATCH) ? FELLERS.get(tree) : null;
        ServerPlayer feller = id == null || tree.getServer() == null ? null : tree.getServer().getPlayerList().getPlayer(id);
        return feller == null || feller == hurt ? damage : new DamageSource(damage.typeHolder(), tree, feller);
    }
}
