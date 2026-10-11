package net.camacraft.camafy.mixin.vmod;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * VMod 1.9's toolgun pastes every ship static and sets it moving ten ticks later, from a table keyed by the pasting
 * player's id ({@code SchematicActionsQueue.queueShipsUnfreezeEvent}). A second paste within those ten ticks (the
 * owner duplicating single-block ships one after another) replaced the first paste's entry, so its ships were never
 * set moving: they stayed static until the physgun grabbed them. Here a new entry for the same id takes the ships of
 * the one it replaces along (the earlier paste's ships wait the new ten ticks), so every pasted ship is let go
 * ({@code valkyrienSkies.vmodPastesAllLetGo}). By name ({@code @Pseudo}) and plain Mixin; applied only with VMod 1.9
 * ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "net.spaceeye.vmod.schematic.SchematicActionsQueue", remap = false)
public abstract class VModUnfreezeMergeMixin {

    @Shadow
    @Final
    private static ConcurrentHashMap<UUID, Object> unfreezeData;

    @Unique
    private static Method camafy$getShips;
    @Unique
    private static Constructor<?> camafy$newEntry;
    @Unique
    private static boolean camafy$broken;
    /** -Dcamafy.vmodPastesAllLetGo=false turns it off for a run (the harness's before/after). */
    @Unique
    private static final boolean camafy$FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.vmodPastesAllLetGo"));

    @Inject(method = "queueShipsUnfreezeEvent(Ljava/util/UUID;Ljava/util/List;I)V", at = @At("HEAD"), cancellable = true,
            require = 0, remap = false)
    private void camafy$keepEarlierPaste(UUID uuid, List<?> ships, int time, CallbackInfo ci) {
        if (camafy$broken || camafy$FORCED_OFF || !CamafyConfig.vmodPastesAllLetGo() || uuid == null || ships == null) return;
        Object earlier = unfreezeData.get(uuid);
        if (earlier == null) return;
        try {
            if (camafy$getShips == null) {
                camafy$getShips = earlier.getClass().getMethod("getShips");
                camafy$newEntry = earlier.getClass().getConstructor(List.class, int.class);
            }
            List<Object> all = new ArrayList<>((List<?>) camafy$getShips.invoke(earlier));
            for (Object ship : ships) if (!all.contains(ship)) all.add(ship);
            unfreezeData.put(uuid, camafy$newEntry.newInstance(all, time));
            ci.cancel();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            camafy$broken = true;
            Camafy.LOGGER.warn("Camafy: VMod's paste queue isn't what its fix was written for; pastes are left to VMod ({})", e.toString());
        }
    }
}
