package net.camacraft.camafy.compat.carryon;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.mob.herd.Herds;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;

/**
 * A baby herd animal picked up with Carry On is, for its herd, an attack on it by the player who took it (0.1.152, patch
 * {@code herd_baby_carry}; {@link Herds#babyTaken}). Carry On 2.1 posts {@code tschipp.carryon.events.EntityPickupEvent}
 * on Forge's bus just before it takes a mob into a player's arms; Camafy listens last, by name (nothing here needs Carry
 * On to compile), and only for a pickup no other listener refused. Carry On may still turn the pickup down after its
 * event (a script's conditions), so the herd hears of it a moment later, once the baby is out of the world and the
 * player carries something. Without Carry On, with the patch off or with {@code -Dcamafy.herdBabyCarry=false}, nothing
 * is registered.
 */
public final class CarryOnHerds {
    private static final String EVENT = "tschipp.carryon.events.EntityPickupEvent";

    private static MethodHandle player;
    private static MethodHandle target;
    private static volatile boolean failed;

    private CarryOnHerds() {
    }

    public static void init(IEventBus forge) {
        if (!ModPresence.isLoaded(CarryOn.MOD_ID) || "false".equals(System.getProperty("camafy.herdBabyCarry"))) return;
        if (!Patches.isOn(Herds.BABY_TAKEN)) return;
        try {
            Class<? extends Event> type = Class.forName(EVENT, true, CarryOnHerds.class.getClassLoader()).asSubclass(Event.class);
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            player = lookup.findGetter(type, "player", ServerPlayer.class);
            target = lookup.findGetter(type, "target", Entity.class);
            listen(forge, type);
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            Camafy.LOGGER.warn("[Camafy] Carry On's pickup event wasn't found ({}); herds don't hear of babies picked up", e.toString());
        }
    }

    private static <T extends Event> void listen(IEventBus forge, Class<T> type) {
        forge.addListener(EventPriority.LOWEST, false, type, CarryOnHerds::pickedUp);
    }

    private static void pickedUp(Event event) {
        if (failed) return;
        ServerPlayer taker;
        Entity taken;
        try {
            taker = (ServerPlayer) player.invoke(event);
            taken = (Entity) target.invoke(event);
        } catch (Throwable t) {
            failed = true;
            Camafy.LOGGER.warn("[Camafy] Carry On's pickup event couldn't be read ({}); herds don't hear of babies picked up", t.toString());
            return;
        }
        if (taker == null || !(taken instanceof PathfinderMob baby) || !baby.isBaby() || !Herds.member(baby)) return;
        MinecraftServer server = taker.getServer();
        if (server == null) return;
        server.tell(new TickTask(server.getTickCount(), () -> {
            if (baby.isRemoved() && CarryOn.isCarrying(taker)) Herds.babyTaken(baby, taker);
        }));
    }
}
