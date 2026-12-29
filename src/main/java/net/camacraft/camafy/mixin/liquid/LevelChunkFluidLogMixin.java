package net.camacraft.camafy.mixin.liquid;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.camacraft.camafy.liquid.logging.FluidLogChunk;
import net.camacraft.camafy.liquid.logging.FluidLogging;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Fluid-logging's record on each chunk ({@link FluidLogChunk}), and the chunk's fluid lookup answering
 * it: a block holding water whose record names another liquid holds that liquid. One volatile read
 * (no allocation) while the chunk has no records. The record goes when its block stops holding
 * water-type liquid; a client's chunk refilled from a packet starts without records (the server sends
 * them after it). Plain Mixin, no MixinExtras: mods that build on Camafy run these in their dev runs.
 */
@Mixin(value = LevelChunk.class, priority = 900)
public abstract class LevelChunkFluidLogMixin implements FluidLogChunk {
    @Unique
    @Nullable
    private volatile Long2ObjectMap<Fluid> camafy$logs;

    @Override
    public Long2ObjectMap<Fluid> camafy$fluidLogs() {
        return camafy$logs;
    }

    @Override
    public void camafy$setFluidLogs(@Nullable Long2ObjectMap<Fluid> logs) {
        camafy$logs = logs;
        if (logs != null && !logs.isEmpty()) FluidLogging.noteRecords();
    }

    @Redirect(method = "getFluidState(III)Lnet/minecraft/world/level/material/FluidState;", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/LevelChunkSection;getFluidState(III)Lnet/minecraft/world/level/material/FluidState;"), require = 0)
    private FluidState camafy$loggedFluid(LevelChunkSection section, int localX, int localY, int localZ, int x, int y, int z) {
        FluidState base = section.getFluidState(localX, localY, localZ);
        Long2ObjectMap<Fluid> logs = camafy$logs;
        return logs == null ? base : FluidLogging.inChunk(logs, base, x, y, z);
    }

    @Inject(method = "setBlockState", at = @At("HEAD"))
    private void camafy$forgetLog(BlockPos pos, BlockState state, boolean isMoving, CallbackInfoReturnable<BlockState> cir) {
        Long2ObjectMap<Fluid> logs = camafy$logs;
        if (logs != null && logs.containsKey(pos.asLong()) && !FluidLogging.keepsLog(state)) {
            FluidLogging.forget((LevelChunk) (Object) this, pos);
        }
    }

    @Inject(method = "replaceWithPacketData", at = @At("HEAD"))
    private void camafy$clearOnResend(CallbackInfo ci) {
        camafy$logs = null;
    }
}
