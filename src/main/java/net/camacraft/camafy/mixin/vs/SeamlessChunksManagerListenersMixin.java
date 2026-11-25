package net.camacraft.camafy.mixin.vs;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.camacraft.camafy.compat.vs.impl.ClientShipListeners;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.core.api.event.RegisteredListener;

import java.util.ArrayList;
import java.util.List;

/**
 * Valkyrien Skies 2.4.11's {@code SeamlessChunksManager} (one per client connection) registers two packet handlers on
 * VS's networking and a ship-load listener, all three kept for the game's life and each holding the manager, its
 * connection and through it the world: the handles are kept here and taken back when VS cleans the manager up (its
 * {@code cleanup}, from the connection's {@code close} as the client leaves the world). Patch
 * {@code client_worlds_released} (0.1.121); VS's own class, no remapping; {@code require = 0}; applied only with VS
 * 2.4.11 ({@code CamafyMixinPlugin}); MixinExtras, as VS's own mixins need it.
 */
@Mixin(targets = "org.valkyrienskies.mod.common.assembly.SeamlessChunksManager", remap = false, priority = 1100)
public abstract class SeamlessChunksManagerListenersMixin {
    @Unique
    private List<RegisteredListener> camafy$listeners;

    @Unique
    private void camafy$keep(RegisteredListener handle) {
        if (handle == null) return;
        if (camafy$listeners == null) camafy$listeners = new ArrayList<>();
        camafy$listeners.add(handle);
    }

    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/valkyrienskies/core/impl/networking/simple/SimplePacketNetworking;registerClientHandler1(Lkotlin/reflect/KClass;Lkotlin/jvm/functions/Function1;)Lorg/valkyrienskies/core/api/event/RegisteredListener;"),
            require = 0, remap = false)
    private RegisteredListener camafy$keepPacketHandler(RegisteredListener handle) {
        camafy$keep(handle);
        return handle;
    }

    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/valkyrienskies/core/api/event/ListenableEvent;on(Ljava/util/function/Consumer;)Lorg/valkyrienskies/core/api/event/RegisteredListener;"),
            require = 0, remap = false)
    private RegisteredListener camafy$keepShipLoadListener(RegisteredListener handle) {
        camafy$keep(handle);
        return handle;
    }

    @Inject(method = "cleanup", at = @At("TAIL"), require = 0, remap = false)
    private void camafy$takeBack(CallbackInfo ci) {
        if (!net.camacraft.camafy.client.leak.LeftWorlds.on()) return;
        List<RegisteredListener> list = camafy$listeners;
        camafy$listeners = null;
        ClientShipListeners.unregister(list);
    }
}
