package net.camacraft.camafy.mixin.worldedit;

import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.extension.platform.Capability;
import com.sk89q.worldedit.extension.platform.Watchdog;
import com.sk89q.worldedit.registry.state.Property;
import com.sk89q.worldedit.world.block.BlockState;
import com.sk89q.worldedit.world.block.BlockType;
import net.camacraft.camafy.compat.worldedit.BlockStateGrid;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;

/**
 * WorldEdit 7.2.15 starts in a pack whose blocks have thousands of states (0.1.160, patch
 * {@code worldedit_block_states}; the cause is in {@link BlockStateGrid}): a block's states are made as one grid, and a
 * state finds its neighbours in it. A state WorldEdit makes elsewhere (a fuzzy mask's) keeps its own map and way.
 */
@Mixin(value = BlockState.class, remap = false)
public abstract class BlockStateGridMixin {
    @Shadow @Final @Mutable
    private Map<Property<?>, Object> values;

    @Inject(method = "generateStateMap", at = @At("HEAD"), cancellable = true)
    private static void camafy$statesAsAGrid(BlockType type, CallbackInfoReturnable<Map<Map<Property<?>, Object>, BlockState>> cir) {
        BlockStateGrid grid = new BlockStateGrid(type.getProperties());
        grid.fill(index -> {
            BlockState state = BlockStateInvoker.camafy$make(type);
            ((BlockStateGridMixin) (Object) state).values = grid.view(index);
            return state;
        });
        // as WorldEdit does after each block: the server is busy, not stuck
        Watchdog watchdog = WorldEdit.getInstance().getPlatformManager().queryCapability(Capability.GAME_HOOKS).getWatchdog();
        if (watchdog != null) watchdog.tick();
        cir.setReturnValue(grid);
    }

    @Inject(method = "with(Lcom/sk89q/worldedit/registry/state/Property;Ljava/lang/Object;)Lcom/sk89q/worldedit/world/block/BlockState;",
            at = @At("HEAD"), cancellable = true)
    private void camafy$neighbourInTheGrid(Property<?> property, Object value, CallbackInfoReturnable<BlockState> cir) {
        if (values instanceof BlockStateGrid.Values view) {
            BlockState found = view.with(property, value);
            cir.setReturnValue(found != null ? found : (BlockState) (Object) this);
        }
    }
}
