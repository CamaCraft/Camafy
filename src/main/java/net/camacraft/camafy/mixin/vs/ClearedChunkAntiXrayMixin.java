package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.antixray.AntiXrayChunkContext;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * AntiXray 1.4's section hook survives Valkyrien Skies 2.4.11 emptying a ship's old chunks (0.1.118, patch
 * {@code antixray_ship_moves}; the cause and the repair are in {@link AntiXrayChunkContext}): the chunk being emptied
 * is put where AntiXray's {@code LevelChunkSection} constructor hook reads it, for the length of {@code clearChunk}.
 * {@code clearChunk} isn't a vanilla method: VS's {@code MixinLevelChunk} adds it, so this runs after VS's (priority
 * 1500 against VS's 1000, as {@link ClearedChunkHeightmapsMixin} does) and doesn't remap the name. Applied only with
 * VS 2.4.11 and AntiXray 1.4.x ({@code CamafyMixinPlugin}); {@code require = 0}, so a VS whose own mixin didn't apply
 * can't stop the game from starting.
 */
@Mixin(value = LevelChunk.class, priority = 1500)
public abstract class ClearedChunkAntiXrayMixin {
    @Inject(method = "clearChunk()V", at = @At("HEAD"), remap = false, require = 0)
    private void camafy$antiXrayKnowsTheChunk(CallbackInfo ci) {
        AntiXrayChunkContext.enter((LevelChunk) (Object) this);
    }

    @Inject(method = "clearChunk()V", at = @At("RETURN"), remap = false, require = 0)
    private void camafy$antiXrayContextBack(CallbackInfo ci) {
        AntiXrayChunkContext.exit();
    }
}
