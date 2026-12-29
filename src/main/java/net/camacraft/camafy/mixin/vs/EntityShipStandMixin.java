package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.ShipCarry;
import net.camacraft.camafy.compat.vs.impl.ShipCarryVs;
import net.camacraft.camafy.compat.vs.impl.ShipStandJudge;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.mod.common.util.EntityDraggingInformation;

/**
 * Where Valkyrien Skies 2.4.11 counts a body as standing on a ship ({@link ShipCarry}): its client counts every entity
 * at the end of {@code baseTick}, and both sides count a body as it moves (its collision with ship hulls). What VS had
 * is noted as each begins and {@link ShipCarryVs#afterStand} judges what it wrote when each ends. Priority 1100: after
 * VS's own handlers at the same points. Applied only with VS 2.4.11 ({@code CamafyMixinPlugin}).
 */
@Mixin(value = Entity.class, priority = 1100)
public abstract class EntityShipStandMixin implements ShipStandJudge {

    @Unique
    private boolean camafy$watching;
    @Unique
    private Long camafy$shipBefore;
    @Unique
    private int camafy$ticksBefore;
    @Unique
    private boolean camafy$impulseBefore;
    @Unique
    private AABB camafy$boxBefore;
    @Unique
    private double camafy$spinRate;
    @Unique
    private int camafy$spinLeft;
    @Unique
    private double camafy$carryYawAvg = Double.NaN;
    @Unique
    private int camafy$movesSinceWord = NO_WORD;
    @Unique
    private boolean camafy$onBodyAboard;

    @Inject(method = "baseTick", at = @At("HEAD"))
    private void camafy$beforeBaseTick(CallbackInfo ci) {
        camafy$note();
    }

    @Inject(method = "baseTick", at = @At("TAIL"))
    private void camafy$afterBaseTick(CallbackInfo ci) {
        camafy$judge(false);
    }

    @Inject(method = "move", at = @At("HEAD"))
    private void camafy$beforeMove(MoverType type, Vec3 movement, CallbackInfo ci) {
        if (camafy$onBodyAboard) {
            camafy$onBodyAboard = false; // (the move finds out again)
            ShipCarryVs.backOnTop((Entity) (Object) this);
        }
        camafy$note();
    }

    @Inject(method = "move", at = @At("RETURN"))
    private void camafy$afterMove(MoverType type, Vec3 movement, CallbackInfo ci) {
        camafy$judge(true);
    }

    @Unique
    private void camafy$note() {
        camafy$watching = false;
        if (!ShipCarry.enabled() && !ShipCarry.ignoresShips((Entity) (Object) this)) return;
        EntityDraggingInformation info = ShipCarryVs.info((Entity) (Object) this);
        if (info == null) return;
        camafy$shipBefore = info.getLastShipStoodOn();
        camafy$ticksBefore = info.getTicksSinceStoodOnShip();
        camafy$impulseBefore = info.getShouldImpulseMovement();
        camafy$boxBefore = ((Entity) (Object) this).getBoundingBox();
        camafy$watching = true;
    }

    @Override
    public double camafy$spinRate() {
        return camafy$spinRate;
    }

    @Override
    public int camafy$spinLeft() {
        return camafy$spinLeft;
    }

    @Override
    public void camafy$setSpin(double degreesPerTick, int ticksLeft) {
        camafy$spinRate = ticksLeft > 0 ? degreesPerTick : 0.0;
        camafy$spinLeft = Math.max(0, ticksLeft);
    }

    @Override
    public double camafy$carryYawAvg() {
        return camafy$carryYawAvg;
    }

    @Override
    public void camafy$setCarryYawAvg(double degreesPerTick) {
        camafy$carryYawAvg = degreesPerTick;
    }

    @Override
    public int camafy$movesSinceWord() {
        return camafy$movesSinceWord;
    }

    @Override
    public void camafy$setMovesSinceWord(int moves) {
        camafy$movesSinceWord = moves;
    }

    @Override
    public boolean camafy$onBodyAboard() {
        return camafy$onBodyAboard;
    }

    @Override
    public void camafy$setOnBodyAboard(boolean on) {
        camafy$onBodyAboard = on;
    }

    /** {@code EntityShipStandWallMixin}: where VS ends a move early, the move's own end is never reached. */
    @Override
    public void camafy$judgeStandNow() {
        camafy$judge(true);
    }

    @Unique
    private void camafy$judge(boolean moved) {
        if (!camafy$watching) return;
        camafy$watching = false;
        ShipCarryVs.afterStand((Entity) (Object) this, camafy$shipBefore, camafy$ticksBefore, camafy$impulseBefore, moved ? camafy$boxBefore : null);
    }
}
