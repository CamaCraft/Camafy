package net.camacraft.camafy.combat;

import net.camacraft.camafy.npc.NpcLooks;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * What a combat body is in the world ({@link CombatBodies}). Camafy's own is an armor stand every client is shown as the
 * player ({@link StandBodies}); a mod with player NPCs of its own puts its own in with {@link CombatBodies#setCarrier}
 * (Camafy NPCs does, the owner's choice, 2026-10-25). A carrier's entity stays where it is put, never despawns, sends its
 * hits to {@link CombatBodies#hurt} and turns clicks away; Camafy tags it, dresses it in display copies and keeps it.
 * @since 0.1.51
 */
public interface BodyCarrier {
    /** A body where {@code player} stands, facing their way, drawn as {@code look} with {@code label} over it; null if none could be made. */
    @Nullable
    LivingEntity spawn(ServerPlayer player, NpcLooks.Look look, String label);

    /** Takes a body's entity, and whatever came with it, out of the world; it may be in a chunk that isn't loaded. */
    void remove(MinecraftServer server, ResourceKey<Level> dimension, UUID entity);
}
