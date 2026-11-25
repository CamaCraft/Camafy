package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.impl.ClientShipListeners;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntitySectionStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.valkyrienskies.core.api.event.RegisteredListener;
import org.valkyrienskies.core.impl.hooks.VSEvents;

import java.util.function.Consumer;

/**
 * Keeps the handle of the ship-load listener Valkyrien Skies 2.4.11 hangs on its static {@code ShipLoadEventClient} for
 * every client world's entity storage (in {@code setLevel}, merged into {@code EntitySectionStorage} by VS's own
 * {@code MixinEntitySectionStorage}, which drops the handle), so the world can be let go when the client leaves it
 * ({@link ClientShipListeners}; patch {@code client_worlds_released}, 0.1.121). Priority 1100: applied after VS's
 * mixin, whose method it targets; {@code require = 0} so another VS can't stop the game starting; applied only with VS
 * 2.4.11 ({@code CamafyMixinPlugin}).
 */
@Mixin(value = EntitySectionStorage.class, priority = 1100)
public abstract class EntitySectionStorageShipLoadMixin {

    @Redirect(method = "setLevel(Lnet/minecraft/world/level/Level;)V",
            at = @At(value = "INVOKE", target = "Lorg/valkyrienskies/core/impl/hooks/VSEvents$ShipLoadEventClient$Companion;on(Ljava/util/function/Consumer;)Lorg/valkyrienskies/core/api/event/RegisteredListener;", remap = false),
            require = 0, remap = false)
    @SuppressWarnings({"unchecked", "rawtypes"})
    private RegisteredListener camafy$keepShipLoadListener(VSEvents.ShipLoadEventClient.Companion event, Consumer listener, Level level) {
        RegisteredListener handle = event.on(listener);
        ClientShipListeners.kept(level, handle);
        return handle;
    }
}
