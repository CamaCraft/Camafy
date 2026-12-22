package net.camacraft.camafy.client.compat.jer;

import com.mojang.logging.LogUtils;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.slf4j.Logger;

import java.util.function.BooleanSupplier;

/**
 * Just Enough Resources reads the loot tables of every mod for its pages (patch {@code jer_loot_ahead}). On a server the
 * client has none, so JER loads them itself, once per session, and the game stands still for it in the middle of JEI's
 * start: 2.7 s in a big pack. The load is JER's own, started when the player begins to connect instead: it runs on the
 * game's worker threads while the servers' handshake is waited for, and JER finds it done. When it isn't, JER waits for
 * the rest of it.
 */
public final class JerLootAhead {
    private static final Logger LOGGER = LogUtils.getLogger();

    private static boolean started;
    private static boolean ahead;
    private static BooleanSupplier loaded;

    private JerLootAhead() {
    }

    public static void init(IEventBus forgeBus) {
        if (!ModPresence.isLoaded("jeresources") || !Patches.isOn("jer_loot_ahead")
                || "false".equals(System.getProperty("camafy.jerLootAhead"))) return;
        forgeBus.addListener(EventPriority.LOWEST, (ScreenEvent.Opening event) -> {
            if (event.getNewScreen() instanceof ConnectScreen) start();
        });
    }

    private static void start() {
        if (started || Minecraft.getInstance().hasSingleplayerServer()) return;
        started = true;
        ahead = true;
        try {
            Class.forName("jeresources.util.LootTableHelper").getMethod("getLootDataManager").invoke(null);
        } catch (ReflectiveOperationException | LinkageError e) {
            LOGGER.warn("Just Enough Resources' loot tables could not be loaded ahead; it loads them itself", e);
        } finally {
            ahead = false;
        }
    }

    /** Whether JER's load is being started ahead: there is no world to ask, and nobody waits for it. */
    public static boolean ahead() {
        return ahead;
    }

    public static void leaveRunning(BooleanSupplier done) {
        loaded = done;
    }

    /** Before JER uses its tables: what is left of a load started ahead. */
    public static void await() {
        BooleanSupplier done = loaded;
        if (ahead || done == null) return;
        loaded = null;
        if (!done.getAsBoolean()) Minecraft.getInstance().managedBlock(done);
    }
}
