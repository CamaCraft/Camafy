package net.camacraft.camafy.mixin.client.jer;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.camacraft.camafy.client.compat.jer.JerLootAhead;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.loot.LootDataManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Just Enough Resources' loot tables, started ahead of JEI and waited for only when it needs them ({@link JerLootAhead}). */
@Pseudo
@Mixin(targets = "jeresources.util.LootTableHelper", remap = false)
public abstract class LootTableHelperAheadMixin {
    @Inject(method = "getLootDataManager", at = @At("HEAD"), remap = false, require = 0)
    private static void camafy$await(CallbackInfoReturnable<LootDataManager> cir) {
        JerLootAhead.await();
    }

    // no world yet: JER would make a world of its own to ask it for its server
    @WrapOperation(method = "getLootDataManager", at = @At(value = "INVOKE",
            target = "Ljava/util/Optional;orElseGet(Ljava/util/function/Supplier;)Ljava/lang/Object;", remap = false), remap = false, require = 0)
    private static Object camafy$noWorldYet(Optional<?> level, Supplier<?> other, Operation<Object> original) {
        return JerLootAhead.ahead() ? null : original.call(level, other);
    }

    @WrapOperation(method = "getLootDataManager", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;m_7654_()Lnet/minecraft/server/MinecraftServer;", remap = false), remap = false, require = 0)
    private static MinecraftServer camafy$noServer(Level level, Operation<MinecraftServer> original) {
        return level == null ? null : original.call(level);
    }

    @WrapOperation(method = "getLootDataManager", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Minecraft;m_18701_(Ljava/util/function/BooleanSupplier;)V", remap = false), remap = false, require = 0)
    private static void camafy$leaveRunning(Minecraft minecraft, BooleanSupplier done, Operation<Void> original) {
        if (JerLootAhead.ahead()) JerLootAhead.leaveRunning(done);
        else original.call(minecraft, done);
    }
}
