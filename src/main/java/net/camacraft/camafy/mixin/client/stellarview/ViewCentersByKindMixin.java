package net.camacraft.camafy.mixin.client.stellarview;

import net.camacraft.camafy.client.stellarview.StellarViewSkies;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.HashMap;

/**
 * Stellar View's view-center lookups answer a world without a view center of its own with its kind's
 * ({@link StellarViewSkies}, {@code stellarView.viewCenterByKind}): the id each lookup by id takes is swapped at its
 * head, and the lookup by level is answered from the map with the swapped id. Plain Mixin, by name ({@code @Pseudo}:
 * Stellar View isn't needed to compile Camafy), every injection optional, applied only with Stellar View 0.x
 * ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "net.povstalec.stellarview.client.render.ViewCenters", remap = false)
public abstract class ViewCentersByKindMixin {
    @Shadow(remap = false)
    @Final
    private static HashMap<ResourceLocation, Object> VIEW_CENTER_MAP;

    @ModifyVariable(method = {
            "isViewCenterPresent(Lnet/minecraft/resources/ResourceLocation;)Z",
            "getViewCenter(Lnet/minecraft/resources/ResourceLocation;)Lnet/povstalec/stellarview/client/resourcepack/ViewCenter;",
            "renderViewCenterSky(Lnet/minecraft/resources/ResourceLocation;Lnet/minecraft/client/multiplayer/ClientLevel;IFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/Camera;Lorg/joml/Matrix4f;ZLjava/lang/Runnable;)Z"},
            at = @At("HEAD"), argsOnly = true, ordinal = 0, remap = false, require = 0)
    private static ResourceLocation camafy$ofItsKind(ResourceLocation id) {
        return StellarViewSkies.viewCenterFor(id, id != null && VIEW_CENTER_MAP.containsKey(id));
    }

    @Inject(method = "getViewCenter(Lnet/minecraft/client/multiplayer/ClientLevel;)Lnet/povstalec/stellarview/client/resourcepack/ViewCenter;",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$levelOfItsKind(ClientLevel level, CallbackInfoReturnable<Object> cir) {
        ResourceLocation id = level.dimension().location();
        if (VIEW_CENTER_MAP.containsKey(id)) return;
        ResourceLocation kind = StellarViewSkies.viewCenterFor(id, false);
        if (!kind.equals(id)) cir.setReturnValue(VIEW_CENTER_MAP.get(kind));
    }
}
