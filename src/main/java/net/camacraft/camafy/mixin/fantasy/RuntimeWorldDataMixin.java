package net.camacraft.camafy.mixin.fantasy;

import net.camacraft.camafy.compat.fantasy.FantasyWorldData;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Nucleoid Fantasy's world keeps its own level data when another mod has wrapped it ({@link FantasyWorldData},
 * {@code worlds.fantasyWorldsKeepTheirData}): checked at the end of its constructor and before its {@code getSeed}
 * ({@code m_7328_}, Fantasy ships with SRG names), which casts the data to Fantasy's own and is asked from inside the
 * constructor by Blueprint. Plain Mixin, by name ({@code @Pseudo}), each injection optional, applied only with Fantasy
 * ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "xyz.nucleoid.fantasy.RuntimeWorld", remap = false)
public abstract class RuntimeWorldDataMixin {

    @Inject(method = "<init>", at = @At("RETURN"), remap = false, require = 0)
    private void camafy$keepDataMade(CallbackInfo ci) {
        FantasyWorldData.keep((ServerLevel) (Object) this);
    }

    @Inject(method = "m_7328_", at = @At("HEAD"), remap = false, require = 0)
    private void camafy$keepDataForSeed(CallbackInfoReturnable<Long> cir) {
        FantasyWorldData.keep((ServerLevel) (Object) this);
    }
}
