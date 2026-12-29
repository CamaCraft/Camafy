package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.client.vs.ShipGlide;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Where a client takes in the place of a body on a ship that isn't a mob ({@link ShipGlide}). The target is the Kotlin lambda
 * Valkyrien Skies 2.4.11 compiled its handler to, so this applies to that build only ({@code CamafyMixinPlugin}).
 */
@Mixin(targets = "org.valkyrienskies.mod.common.networking.VSGamePackets", remap = false)
public abstract class ShipMotionGlideMixin {
    /** Not back to where the last frame drew it. */
    @Redirect(method = "registerHandlers$lambda$11$lambda$6", at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/entity/Entity;setPos(DDD)V"), remap = false, require = 0)
    private static void camafy$staysWhereItIs(Entity entity, double x, double y, double z) {}

    @Redirect(method = "registerHandlers$lambda$11$lambda$6", at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/entity/Entity;lerpTo(DDDFFIZ)V"), remap = false, require = 0)
    private static void camafy$glidesInTheWorldsAxes(Entity entity, double x, double y, double z, float yaw, float pitch, int steps, boolean teleport) {
        ShipGlide.begin(entity, x, y, z, yaw, pitch, steps, teleport);
    }
}
