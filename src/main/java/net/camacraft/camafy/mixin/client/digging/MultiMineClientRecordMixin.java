package net.camacraft.camafy.mixin.client.digging;

import net.camacraft.camafy.compat.digging.DigSync;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Multimine's client and a refused block (patch {@code multimine_digging}). Multimine's server answers a progress
 * report on a block it refuses (its {@code bannedBlocks}: the pack bans logs and TreeChop's chopped logs) with a
 * progress of -1. Its client then dropped its record of the block without taking away the crack it had drawn for it
 * (a crack of its own, under the record's slot number, at the stage of the last report), and when it held no record
 * it stored a new one at -1. Those cracks stayed on the log for up to 20 seconds at a stage of their own, over the
 * player's own: here a refusal takes the record's crack with it and stores nothing. Plain Mixin, by name
 * ({@code @Pseudo}): nothing without Multimine.
 */
@Pseudo
@Mixin(targets = "atomicstryker.multimine.client.MultiMineClient", remap = false)
public abstract class MultiMineClientRecordMixin {
    @Unique private static Field camafy$records;
    @Unique private static Method camafy$getPos;
    @Unique private static boolean camafy$failed;

    @Inject(method = "updateLocalPartialBlock", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$refused(int x, int y, int z, float progress, boolean regenerating, CallbackInfo ci) {
        if (progress >= 0F || camafy$failed || !DigSync.on()) return;
        try {
            if (camafy$records == null) {
                Field f = getClass().getDeclaredField("partiallyMinedBlocksArray");
                f.setAccessible(true);
                camafy$getPos = Class.forName("atomicstryker.multimine.common.PartiallyMinedBlock").getMethod("getPos");
                camafy$records = f;
            }
            Object[] records = (Object[]) camafy$records.get(this);
            BlockPos pos = new BlockPos(x, y, z);
            Minecraft mc = Minecraft.getInstance();
            for (int i = 0; i < records.length; i++) {
                if (records[i] != null && pos.equals(camafy$getPos.invoke(records[i]))) {
                    if (mc.level != null) mc.level.destroyBlockProgress(i, pos, 10);
                    records[i] = null;
                }
            }
            ci.cancel();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            camafy$failed = true;
        }
    }
}
