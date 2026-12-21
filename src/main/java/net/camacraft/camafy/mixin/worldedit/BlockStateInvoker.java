package net.camacraft.camafy.mixin.worldedit;

import com.sk89q.worldedit.world.block.BlockState;
import com.sk89q.worldedit.world.block.BlockType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** WorldEdit's block states are made by its own package alone (0.1.160, {@link BlockStateGridMixin}). */
@Mixin(value = BlockState.class, remap = false)
public interface BlockStateInvoker {
    @Invoker("<init>")
    static BlockState camafy$make(BlockType type) {
        throw new AssertionError();
    }
}
