package net.camacraft.camafy.mixin.twilightforest;

import net.camacraft.camafy.compat.twilightforest.TwilightWorldgenThreads;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Each thread gets its own copy of Twilight Forest 4.3.2508's static stronghold-stone picker, which lich towers, tower
 * beards and knight strongholds fill their walls with ({@link TwilightWorldgenThreads#strongholdStones}, patch
 * {@code twilight_worldgen_threads}). Plain Mixin, by name ({@code @Pseudo}), applied only with Twilight Forest
 * 4.3.2508 ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "twilightforest.world.components.structures.TFStructureComponentOld", remap = false)
public abstract class TFStructureComponentOldStonesMixin {

    @Inject(method = "getStrongholdStones()Lnet/minecraft/world/level/levelgen/structure/StructurePiece$BlockSelector;",
            at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void camafy$ownStones(CallbackInfoReturnable<StructurePiece.BlockSelector> cir) {
        if (!TwilightWorldgenThreads.on()) return;
        StructurePiece.BlockSelector own = TwilightWorldgenThreads.strongholdStones(cir.getReturnValue());
        if (own != cir.getReturnValue()) cir.setReturnValue(own);
    }
}
