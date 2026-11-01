package net.camacraft.camafy.mixin.tick;

import net.camacraft.camafy.tick.TickRates;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * 1.20.3's {@code Level.tickBlockEntities} while the game doesn't run normally, on the server and on a client told
 * so: the tickers are kept up (pending ones added, removed ones dropped) and none is ticked.
 *
 * @since 0.1.57
 */
@Mixin(Level.class)
public abstract class LevelFreezeMixin {
    @Shadow @Final protected List<TickingBlockEntity> blockEntityTickers;
    @Shadow @Final private List<TickingBlockEntity> pendingBlockEntityTickers;
    @Shadow private boolean tickingBlockEntities;

    @Shadow
    public abstract ProfilerFiller getProfiler();

    @Inject(method = "tickBlockEntities", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenBlockEntities(CallbackInfo ci) {
        if (TickRates.of((Level) (Object) this).runsNormally()) return;
        ProfilerFiller profiler = getProfiler();
        profiler.push("blockEntities");
        tickingBlockEntities = true;
        if (!pendingBlockEntityTickers.isEmpty()) {
            blockEntityTickers.addAll(pendingBlockEntityTickers);
            pendingBlockEntityTickers.clear();
        }
        blockEntityTickers.removeIf(TickingBlockEntity::isRemoved);
        tickingBlockEntities = false;
        profiler.pop();
        ci.cancel();
    }
}
