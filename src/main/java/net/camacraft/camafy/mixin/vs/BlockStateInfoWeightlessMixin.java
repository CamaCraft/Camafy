package net.camacraft.camafy.mixin.vs;

import kotlin.Pair;
import net.camacraft.camafy.compat.vs.impl.WeightlessBlocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Light blocks are nothing to Valkyrien Skies 2.4.11 ({@code valkyrienSkies.weightlessLightBlocks},
 * {@link WeightlessBlocks}): a dry one is air to it, a waterlogged one the water it holds, in a ship and in the world.
 *
 * <p>Every block VS's physics knows about goes through here: {@code BlockStateInfo.iterateRegistry} answers each
 * block state's mass and its voxel type once (then cached per thread), and that pair is what a ship's mass,
 * inertia and box, its air pockets (pocket buoyancy) and every physics voxel, a ship's and the terrain's, are made
 * of. VS gives {@code minecraft:light} a ton by default and, from its empty collision shape, the shape of a full
 * solid cube; a waterlogged one is that cube with water in it (the owner's reports of lights moving ships,
 * 2026-10-03).</p>
 *
 * <p>Here the answer for those states ({@link WeightlessBlocks#applies}) is VS's own voxel type for air, or for the
 * water a waterlogged one holds (so the water a light sits in keeps buoying what floats in it), and no mass at all
 * (VS gave a waterlogged one its water's ton). Placing or removing one changes nothing VS keeps.
 * This targets VS's private {@code iterateRegistry} rather than registering a provider: VS 2.4.11 sorts its
 * provider registry once, in its own constructor, and a provider added later is never asked. Applied only with
 * VS 2.4.11 ({@code CamafyMixinPlugin}); {@code require = 0} so a VS whose method changed can't stop the game from
 * starting.</p>
 */
@Mixin(targets = "org.valkyrienskies.mod.common.BlockStateInfo", remap = false)
public abstract class BlockStateInfoWeightlessMixin {

    @Shadow(remap = false)
    private Pair<Double, Object> iterateRegistry(BlockState blockState) {
        throw new AssertionError();
    }

    @Inject(method = "iterateRegistry", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private void camafy$weightlessLightBlocks(BlockState blockState, CallbackInfoReturnable<Pair<Double, Object>> cir) {
        if (cir.getReturnValue() == null || !WeightlessBlocks.applies(blockState)) return;
        // the voxel of what the cell holds without the light: air, or the light's water (never a light block itself,
        // so no loop); never any mass
        Pair<Double, Object> instead = iterateRegistry(WeightlessBlocks.standIn(blockState));
        if (instead != null && instead.getSecond() != null) cir.setReturnValue(new Pair<>(0.0, instead.getSecond()));
    }
}
