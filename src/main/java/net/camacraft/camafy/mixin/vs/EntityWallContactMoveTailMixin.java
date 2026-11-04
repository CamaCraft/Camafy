package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.CamafyConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

/**
 * A move that ends against a wall still finishes ({@code valkyrienSkies.wallContactFinishesTheMove} in camafy-common.toml,
 * on; {@code -Dcamafy.wallContactFinishesTheMove=false} turns it off). Applied only with Valkyrien Skies 2.4.11
 * ({@code CamafyMixinPlugin}).
 *
 * <p>The owner (2026-11-02, main pack): "If I walk up to a wall and keep pressing forward with a hole next to me, as
 * I'm pushing against the wall, when I go over the hole I fall at an extremely fast speed. It's almost like hugging a
 * wall moving forward causes my velocity to build up for some reason?" It does. Valkyrien Skies 2.4.11's
 * {@code mixin.feature.entity_collision.MixinEntity.redirectSetVelocity} is a cancellable injection at the one
 * {@code setDeltaMovement(DDD)} call in {@code Entity.move}, the horizontal-collision branch: it puts its own collision
 * response in place of vanilla's hard zero (the velocity's part along the contact normal taken out, so a body slides
 * along a hull's slanted face), calls {@code tryCheckInsideBlocks} and then cancels the rest of {@code move}, every
 * time, for every entity on both sides. Everything vanilla does after that call is skipped for a body touching a wall:
 * {@code Block.updateEntityAfterFallOn} (the floor zeroing the vertical velocity, slime's bounce, the bed's), {@code
 * stepOn} (magma's burn, the slime's slow), the step sounds and vibrations with {@code walkDist}/{@code moveDist},
 * the block speed factor (soul sand, honey), the fire-extinguish checks and the profiler's pop. So a body standing on
 * the floor while pressing into a wall keeps its vertical velocity, gravity adds to it every tick ((vy - 0.08) x 0.98:
 * -0.078, -0.155, -0.231, ...), the floor still clips the position, and when the floor ends the body leaves at the
 * accumulated speed: in the pack harness ({@code fs_wallhug}) a player 81 ticks against a wall left a 2x2 hole already
 * falling at 3.19 blocks a tick against 0.16 from a free walk, landed in 3 ticks instead of 16, and Full Stop billed the
 * impact at 13 to 20 damage; sprinting 2.84.
 *
 * <p>Here, at the same injection point and before VS's handler (priority 900 against its 1000), the tail of vanilla's
 * {@code move} from the real 1.20.1 class (Forge 47's {@code Entity.move} after the horizontal response) runs, in its
 * order and with its conditions, except the horizontal response itself (VS's handler does its own next) and {@code
 * tryCheckInsideBlocks} (VS's handler calls it). The path with VS's handler left to run: VS reads the velocity it
 * responds to from {@code getDeltaMovement()}, not from the method's locals, so the vertical zero and the speed factor
 * written here are what it takes out its component from, and nothing of this is undone. The profiler's "rest" section
 * is popped here because VS's cancel skips vanilla's pop (and VS 2.4.11 always cancels at this point).
 */
@Mixin(value = Entity.class, priority = 900)
public abstract class EntityWallContactMoveTailMixin {
    @Shadow
    public float walkDist;
    @Shadow
    public float moveDist;
    @Shadow
    public float flyDist;
    @Shadow
    private float nextStep;
    @Shadow
    public boolean wasOnFire;
    @Shadow
    public boolean isInPowderSnow;
    @Shadow
    private int remainingFireTicks;

    @Shadow
    public abstract Level level();

    @Shadow
    public abstract boolean onGround();

    @Shadow
    public abstract BlockPos getOnPosLegacy();

    @Shadow
    public abstract BlockPos getOnPos();

    @Shadow
    protected abstract Entity.MovementEmission getMovementEmission();

    @Shadow
    public abstract boolean isPassenger();

    @Shadow
    private boolean isStateClimbable(BlockState state) {
        throw new AssertionError();
    }

    @Shadow
    private boolean vibrationAndSoundEffectsFromBlock(BlockPos pos, BlockState state, boolean playStepSound, boolean broadcastGameEvent, Vec3 movement) {
        throw new AssertionError();
    }

    @Shadow
    protected abstract float nextStep();

    @Shadow
    public abstract boolean isInWater();

    @Shadow
    protected abstract void waterSwimSound();

    @Shadow
    public abstract void gameEvent(GameEvent event);

    @Shadow
    protected abstract void processFlappingMovement();

    @Shadow
    protected abstract float getBlockSpeedFactor();

    @Shadow
    public abstract Vec3 getDeltaMovement();

    @Shadow
    public abstract void setDeltaMovement(Vec3 velocity);

    @Shadow
    public abstract AABB getBoundingBox();

    @Shadow
    protected abstract int getFireImmuneTicks();

    @Shadow
    public abstract void setRemainingFireTicks(int ticks);

    @Shadow
    public abstract boolean isInWaterRainOrBubble();

    @Shadow
    protected abstract void playEntityOnFireExtinguishedSound();

    @Shadow
    public abstract boolean isOnFire();

    /** {@code -Dcamafy.wallContactFinishesTheMove=false}: the tail is left skipped, as VS 2.4.11 has it. */
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.wallContactFinishesTheMove"));

    /**
     * Just before VS's handler at the horizontal-collision velocity write: the rest of vanilla's {@code move}.
     * {@code collided} is the move the collision allowed ({@code vec3} in vanilla), the first local of {@code move},
     * which VS's own handler captures the same way.
     */
    @Inject(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;setDeltaMovement(DDD)V"),
            locals = LocalCapture.CAPTURE_FAILHARD)
    private void camafy$finishTheMove(MoverType type, Vec3 movement, CallbackInfo ci, Vec3 collided) {
        if (FORCED_OFF || !CamafyConfig.wallContactFinishesTheMove()) return;
        Entity self = (Entity) (Object) this;
        Level level = level();
        // vanilla's locals at this point: the block the body stands on (getOnPosLegacy, 0.2 below the feet)
        BlockPos onPos = getOnPosLegacy();
        BlockState onState = level.getBlockState(onPos);
        Block block = onState.getBlock();
        if (movement.y != collided.y) {
            block.updateEntityAfterFallOn(level, self);
        }
        if (onGround()) {
            block.stepOn(level, onPos, onState, self);
        }
        Entity.MovementEmission emission = getMovementEmission();
        if (emission.emitsAnything() && !isPassenger()) {
            double dx = collided.x;
            double dy = collided.y;
            double dz = collided.z;
            flyDist += (float) (collided.length() * 0.6D);
            BlockPos stepPos = getOnPos();
            BlockState stepState = level.getBlockState(stepPos);
            boolean climbable = isStateClimbable(stepState);
            if (!climbable) {
                dy = 0.0D;
            }
            walkDist += (float) collided.horizontalDistance() * 0.6F;
            moveDist += (float) Math.sqrt(dx * dx + dy * dy + dz * dz) * 0.6F;
            if (moveDist > nextStep && !stepState.isAir()) {
                boolean samePos = stepPos.equals(onPos);
                boolean played = vibrationAndSoundEffectsFromBlock(onPos, onState, emission.emitsSounds(), samePos, movement);
                if (!samePos) {
                    played |= vibrationAndSoundEffectsFromBlock(stepPos, stepState, false, emission.emitsEvents(), movement);
                }
                if (played) {
                    nextStep = nextStep();
                } else if (isInWater()) {
                    nextStep = nextStep();
                    if (emission.emitsSounds()) {
                        waterSwimSound();
                    }
                    if (emission.emitsEvents()) {
                        gameEvent(GameEvent.SWIM);
                    }
                }
            } else if (stepState.isAir()) {
                processFlappingMovement();
            }
        }
        // VS's handler calls tryCheckInsideBlocks itself, right after its horizontal response
        float speedFactor = getBlockSpeedFactor();
        setDeltaMovement(getDeltaMovement().multiply(speedFactor, 1.0D, speedFactor));
        if (level.getBlockStatesIfLoaded(getBoundingBox().deflate(1.0E-6D)).noneMatch(state -> state.is(BlockTags.FIRE) || state.is(Blocks.LAVA))) {
            if (remainingFireTicks <= 0) {
                setRemainingFireTicks(-getFireImmuneTicks());
            }
            if (wasOnFire && (isInPowderSnow || isInWaterRainOrBubble() || self.isInFluidType((fluidType, height) -> self.canFluidExtinguish(fluidType)))) {
                playEntityOnFireExtinguishedSound();
            }
        }
        if (isOnFire() && (isInPowderSnow || isInWaterRainOrBubble() || self.isInFluidType((fluidType, height) -> self.canFluidExtinguish(fluidType)))) {
            setRemainingFireTicks(-getFireImmuneTicks());
        }
        // vanilla's pop of its "rest" section, which VS's cancel skips
        level.getProfiler().pop();
    }
}
