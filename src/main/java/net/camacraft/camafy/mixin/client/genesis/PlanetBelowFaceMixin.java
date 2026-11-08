package net.camacraft.camafy.mixin.client.genesis;

import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.compat.genesis.GenesisGroundFace;
import org.joml.Quaterniondc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraftforge.client.event.RenderLevelStageEvent;

import java.lang.reflect.Method;

/**
 * The planet below the camera shows the face its world lies on ({@link GenesisGroundFace}). The turn is changed where the
 * drawing begins, so the planet's picture, its shadows and whatever reads the call afterwards (Space Events, Backported
 * Clouds) all take it. Plain Mixin, by name, optional, only with Genesis 0.7.x.
 */
@Pseudo
@Mixin(targets = "shipwrights.genesis.space.renderer.PlanetRenderer", remap = false)
public abstract class PlanetBelowFaceMixin {
    @Unique
    private static final String camafy$ON_CELESTIAL = "shipwrights.genesis.space.VantagePoint$OnCelestial";
    @Unique
    private static boolean camafy$below;
    @Unique
    private static Method camafy$celestialOf;

    @Inject(method = "invoke", at = @At("HEAD"), remap = false, require = 0)
    private void camafy$whichBody(RenderLevelStageEvent event, @Coerce Object celestial, @Coerce Object vantage, CallbackInfo ci) {
        camafy$below = false;
        if (vantage == null || !camafy$ON_CELESTIAL.equals(vantage.getClass().getName())) return;
        try {
            if (camafy$celestialOf == null) camafy$celestialOf = vantage.getClass().getMethod("celestial");
            camafy$below = celestial != null && celestial.equals(camafy$celestialOf.invoke(vantage));
        } catch (ReflectiveOperationException | RuntimeException e) {
            camafy$below = false;
        }
    }

    @ModifyVariable(method = "renderPlanetAt", at = @At("HEAD"), argsOnly = true, remap = false, require = 0)
    private Quaterniondc camafy$groundFaceUp(Quaterniondc rotation) {
        return camafy$below && CamafyConfig.genesisGroundFaceAgrees() ? GenesisGroundFace.belowTurn(rotation) : rotation;
    }
}
