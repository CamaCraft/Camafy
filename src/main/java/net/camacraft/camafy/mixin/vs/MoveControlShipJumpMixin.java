package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.ShipCarry;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.MoveControl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A mob walking on a ship no longer jumps every few ticks ({@link ShipCarry#decksDontMakeMobsJump}). Vanilla's movement
 * control jumps when the block at the mob's own block position has a collision shape whose top is above the mob's feet
 * (the mob is stuck in a block: jump out), and Valkyrien Skies 2.4.11's {@code MixinMoveControl} hands that test a ship
 * block's shape where the world has none: the ship block found at the mob's whole world block position, which lies
 * inside the deck the mob stands on whenever the deck's top isn't at a whole world height (any ship that has moved or
 * turned). The test then compares that shape against the world block's height, reads "stuck" and jumps, every time the
 * jump cooldown runs out, for as long as the mob walks (the owner, 2026-10-18: "as it tries to pathfind it just
 * constantly jumps over and over on the ship"). Here, right where the jump would start: when vanilla's own reason (the
 * next path node a step up and close) doesn't hold and the world block at the mob's position has no shape, the jump
 * stands only if the mob's feet really are inside a ship block, judged in the ship's own frame
 * ({@link ShipCarry#feetInsideShipBlock}); otherwise it is refused, and the control waits for the next tick's node as it
 * would after any tick without a jump. Applied only with VS 2.4.11 ({@code CamafyMixinPlugin}).
 *
 * @since 0.1.43
 */
@Mixin(MoveControl.class)
public abstract class MoveControlShipJumpMixin {

    @Shadow
    @Final
    protected Mob mob;
    @Shadow
    protected double wantedX;
    @Shadow
    protected double wantedY;
    @Shadow
    protected double wantedZ;

    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ai/control/JumpControl;jump()V"),
            cancellable = true)
    private void camafy$noJumpOutOfTheDeck(CallbackInfo ci) {
        if (!ShipCarry.decksDontMakeMobsJump()) return;
        double d0 = wantedX - mob.getX();
        double d1 = wantedZ - mob.getZ();
        double d2 = wantedY - mob.getY();
        // vanilla's own reason: the next node is a step up and close by
        if (d2 > mob.maxUpStep() && d0 * d0 + d1 * d1 < Math.max(1.0F, mob.getBbWidth())) {
            // A path node a step up. On a ship whose deck isn't at a whole world height the path's nodes are: Valkyrien
            // Skies' node evaluator puts a deck's walkable nodes on the whole block above the cell the deck's top is in
            // (a deck top at 101.3 has its nodes at 102, 0.7 above the feet), so every node of a walk along the deck reads
            // as a step up. On a deck the jump stands only if something higher than a step stands in the way.
            boolean onDeck = mob.onGround() && net.camacraft.camafy.compat.vs.ShipEntities.standingOn(mob, 1) != null;
            boolean jump = !onDeck || ShipCarry.blockedAhead(mob, d0, d1, mob.maxUpStep());
            if (ShipCarry.debugDeckJumps) net.camacraft.camafy.Camafy.LOGGER.info("[Camafy deck jump] {} node {} up, {} off, on a deck {}: {}",
                    mob.getType().toShortString(), String.format(java.util.Locale.ROOT, "%.2f", d2),
                    String.format(java.util.Locale.ROOT, "%.2f", Math.sqrt(d0 * d0 + d1 * d1)), onDeck, jump ? "jumps" : "refused");
            if (jump) return;
            ShipCarry.noteDeckJumpRefused();
            ci.cancel();
            return;
        }
        // the world's own block under the mob's position has a shape: vanilla's own reason too
        BlockPos pos = mob.blockPosition();
        if (!mob.level().getBlockState(pos).getCollisionShape(mob.level(), pos).isEmpty()) {
            if (ShipCarry.debugDeckJumps) net.camacraft.camafy.Camafy.LOGGER.info("[Camafy deck jump] {} jumps out of the world's {} at {} (feet {})",
                    mob.getType().toShortString(), mob.level().getBlockState(pos).getBlock(), pos.toShortString(),
                    String.format(java.util.Locale.ROOT, "%.3f", mob.getY()));
            return;
        }
        // only a ship block's shape is left to have asked for the jump: judged in the ship's frame
        if (ShipCarry.feetInsideShipBlock(mob)) return;
        ShipCarry.noteDeckJumpRefused();
        ci.cancel();
    }
}
