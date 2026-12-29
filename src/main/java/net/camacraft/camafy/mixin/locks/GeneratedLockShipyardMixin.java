package net.camacraft.camafy.mixin.locks;

import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * No random locks on a ship's chests (patch {@code locks_on_ships}). Locks Reforged looks through every newly made chunk for
 * chests a structure came with, and takes one that already holds something for treasure. A ship that is put together or
 * taken out of a garage gets newly made chunks too, so the chests its owner had filled could be locked, with no key to them.
 * By name.
 */
@Pseudo
@Mixin(targets = "melonslise.locks.common.worldgen.locks.GeneratedLockCoordinator", remap = false)
public abstract class GeneratedLockShipyardMixin {

    @ModifyVariable(method = "onChunkLoad", at = @At("HEAD"), argsOnly = true, remap = false, require = 0)
    private static boolean camafy$madeForAShip(boolean newChunk, ServerLevel level, LevelChunk chunk) {
        ChunkPos pos = chunk.getPos();
        return newChunk && !Ships.inShipyard(level, pos.getMiddleBlockX(), 0.0, pos.getMiddleBlockZ());
    }
}
