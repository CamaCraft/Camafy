package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.FireAcrossShips;
import net.camacraft.camafy.minigame.MatchPolicies;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fire between ships and the world, and ship to ship ({@code compat.vs.impl.FireAcrossShips},
 * {@code valkyrienSkies.fireSpreadsAcrossShips}): at the tail of a fire block's tick, where Valkyrien Skies 2.4.11's
 * own {@code FireMixin} spreads it into the other frames, vanilla's spread is run from the fire's cell in each other
 * frame instead (its six neighbours there may burn, empty cells round it may catch, as the same fire would in its own
 * frame), only while {@code doFireTick} is on and the fire is still there; VS's handler is then cancelled. Priority 900:
 * before VS's handler at the same point (default 1000), so cancelling here skips it. Switch off: VS's own handler runs.
 * Applied only with VS 2.4.11 ({@code CamafyMixinPlugin}).
 */
@Mixin(value = FireBlock.class, priority = 900)
public abstract class FireBlockShipSpreadMixin {
    @Shadow
    @Final
    public static IntegerProperty AGE;

    @Shadow
    private void tryCatchFire(Level level, BlockPos pos, int chance, RandomSource random, int age, Direction face) {
        throw new AssertionError();
    }

    @Shadow
    private BlockState getStateWithAge(LevelAccessor level, BlockPos pos, int age) {
        throw new AssertionError();
    }

    @Shadow
    protected abstract boolean isNearRain(Level level, BlockPos pos);

    @Shadow
    private int getIgniteOdds(LevelReader level, BlockPos pos) {
        throw new AssertionError();
    }

    @Inject(method = "tick", at = @At("TAIL"), cancellable = true)
    private void camafy$spreadAcrossShips(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (!FireAcrossShips.enabled()) return;
        ci.cancel(); // Valkyrien Skies' own spread at this point is replaced by this one
        if (!level.getGameRules().getBoolean(GameRules.RULE_DOFIRETICK)) return;
        BlockState now = level.getBlockState(pos);
        if (!(now.getBlock() instanceof FireBlock)) return; // it went out this tick (rain, nothing to stand on)
        int age = now.getValue(AGE);
        for (BlockPos other : FireAcrossShips.otherFrames(level, pos)) {
            if (!level.isLoaded(other)) continue;
            if (level.isWaterAt(other)) {
                level.removeBlock(pos, false); // the fire's place in the other frame is under water
                return;
            }
            boolean humid = level.getBiome(other).is(BiomeTags.INCREASED_FIRE_BURNOUT);
            int k = humid ? -50 : 0;
            for (Direction d : Direction.values()) {
                BlockPos n = other.relative(d);
                if (!MatchPolicies.mayAlter(level, n, null)) continue;
                tryCatchFire(level, n, (d.getAxis() == Direction.Axis.Y ? 250 : 300) + k, random, age, d.getOpposite());
            }
            BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dy = -1; dy <= 4; dy++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        int odds = 100 + (dy > 1 ? (dy - 1) * 100 : 0);
                        cell.setWithOffset(other, dx, dy, dz);
                        if (!level.isLoaded(cell)) continue;
                        int ignite = getIgniteOdds(level, cell);
                        if (ignite <= 0) continue;
                        int chance = (ignite + 40 + level.getDifficulty().getId() * 7) / (age + 30);
                        if (humid) chance /= 2;
                        if (chance > 0 && random.nextInt(odds) <= chance && (!level.isRaining() || !isNearRain(level, cell))
                                && MatchPolicies.mayAlter(level, cell, null)) {
                            int newAge = Math.min(15, age + random.nextInt(5) / 4);
                            level.setBlock(cell, getStateWithAge(level, cell, newAge), 3);
                        }
                    }
                }
            }
        }
    }
}
