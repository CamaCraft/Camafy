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
 * Light blocks weigh nothing to Valkyrien Skies 2.4.11 ({@code valkyrienSkies.weightlessLightBlocks},
 * {@link WeightlessBlocks}). VS asks its block-info providers for each block state's mass and physics type once
 * ({@code BlockStateInfo.iterateRegistry}, then cached per thread): its data-pack masses first, then a default
 * that gives every block that isn't air {@code defaultBlockMass}, 1000 kg. {@code minecraft:light} isn't air, so
 * each light on a ship (the debug block, and every light Lively Lighting places into a ship it lights) weighed a
 * ton and shifted the ship's centre of mass; a ship carrying them floated and turned like another ship.
 *
 * <p>Here the answer for those states ({@link WeightlessBlocks#applies}) keeps VS's physics type and gets no mass,
 * or for a waterlogged one the mass VS gives its water. Ship mass is the sum VS keeps as blocks change,
 * so the light blocks a lit ship gains and loses no longer move it. This targets VS's private
 * {@code iterateRegistry} rather than registering a provider: VS 2.4.11 sorts its provider registry once, in its
 * own constructor, and a provider added later is never asked. Applied only with VS 2.4.11
 * ({@code CamafyMixinPlugin}); {@code require = 0} so a VS whose method changed can't stop the game from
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
        Pair<Double, Object> answer = cir.getReturnValue();
        if (answer == null || !WeightlessBlocks.applies(blockState)) return;
        BlockState water = WeightlessBlocks.liquidOf(blockState);
        double mass = 0.0;
        if (water != null) {
            Pair<Double, Object> waters = iterateRegistry(water);
            if (waters != null && waters.getFirst() != null) mass = waters.getFirst();
        }
        cir.setReturnValue(new Pair<>(mass, answer.getSecond()));
    }
}
