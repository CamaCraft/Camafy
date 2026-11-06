package net.camacraft.camafy.mixin.client.vs;

import net.camacraft.camafy.client.CamafyClientConfig;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.FrustumIntersection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Valkyrien Skies 2.4.11 wraps Flywheel's {@code AbstractBlockEntityVisual.isVisible} so a block entity on a ship is
 * tested where the ship is, but it hands the frustum world coordinates, and Flywheel's frustum is relative to its render
 * origin (which follows the camera once it is about 100 blocks away). Away from the world's origin every block entity
 * visual was then "outside the frustum" on every frame, so a visual that checks it before moving stopped moving: chests
 * with a Flywheel backend on stayed shut while their block entity opened ({@code chest_flw}: 118 of 118 frames at x
 * 14000, none of 156 at x 30). Here the same ship-aware position is taken back to the render origin
 * ({@code pos - visualPos}) and the answer given at the head, in place of Valkyrien Skies' wrapped call. Only with
 * Valkyrien Skies 2.4.11 and Flywheel 1.0.x ({@code CamafyMixinPlugin}); {@code valkyrienSkies.blockEntityVisualsUseTheRenderOrigin}
 * (read live), {@code -Dcamafy.blockEntityVisualRenderOrigin=false} leaves the mixin out.
 *
 * @since 0.1.77
 */
@Pseudo
@Mixin(targets = "dev.engine_room.flywheel.lib.visual.AbstractBlockEntityVisual", remap = false)
public abstract class BlockEntityVisualRenderOriginMixin {
    /** Flywheel's {@code MoreMath.SQRT_3_OVER_2}, the sphere round a block. */
    private static final float BLOCK_RADIUS = 0.8660254F;

    @Shadow(remap = false)
    @Final
    protected BlockEntity blockEntity;

    @Shadow(remap = false)
    @Final
    protected BlockPos pos;

    @Shadow(remap = false)
    @Final
    protected BlockPos visualPos;

    @Inject(method = "isVisible(Lorg/joml/FrustumIntersection;)Z", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void camafy$fromTheRenderOrigin(FrustumIntersection frustum, CallbackInfoReturnable<Boolean> cir) {
        if (!CamafyClientConfig.blockEntityVisualsUseTheRenderOrigin()) return;
        Level level = blockEntity.getLevel();
        if (level == null) return;
        Vec3 world = Ships.toWorld(level, Vec3.atCenterOf(pos));
        cir.setReturnValue(frustum.testSphere(
                (float) (world.x - (pos.getX() - visualPos.getX())),
                (float) (world.y - (pos.getY() - visualPos.getY())),
                (float) (world.z - (pos.getZ() - visualPos.getZ())),
                BLOCK_RADIUS));
    }
}
