package net.camacraft.camafy.compat.fantasy;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Worlds made and deleted while the server runs by Nucleoid's Fantasy (Multiworld's worlds). Two fixes, each with its
 * switch in {@code [worlds]}:
 *
 * <p><b>{@code fantasyWorldsTick}:</b> Forge's {@code MinecraftServer.tickChildren} ticks the worlds of a cached array
 * ({@code getWorldArray}) that it rebuilds only after {@code markWorldsDirty()}, which only vanilla's own world creation
 * calls. Fantasy (written for Fabric, where the loop reads the server's map) only puts its world in that map, so Forge
 * never ticked a world made after the first tick until a restart. Multiworld's Forge port ticks those worlds itself
 * instead, from a server tick handler ({@code FantasyInitializer}, over {@code RuntimeWorldManager.worldss}), with
 * {@code ServerLevel.tick} alone: no {@code LevelTickEvent} (VS Genesis lifts ships into space from that event and never
 * did, 2026-10-23), no time packets, and a deleted world stays in that map and goes on being ticked. Here Forge is told
 * after Fantasy adds a world and after it deletes one, and the world leaves the port's own map, so Forge ticks it once,
 * with its events. 0.1.46 did only the first, so every world made mid-session was ticked twice a server tick: mobs,
 * crops and the player's tick count ran at double speed, and Full Stop, reading the doubled tick count as skipped ticks,
 * blacked out a player walking about there (the owner, 2026-10-23; fixed in 0.1.47). {@code -Dcamafy.fantasyWorldsTick=false}
 * forces it off for a run.
 *
 * <p><b>{@code fantasyWorldEvents}:</b> Fantasy adds a world to the server and deletes it again without Forge's
 * {@link LevelEvent.Load} and {@link LevelEvent.Unload}, so a mod that learns of worlds from those events knew nothing of
 * a world made after the server started until it restarted: Distant Horizons threw a NullPointerException on every
 * change of world into or out of one (its level was never registered, 2026-10-23) and drew no LODs there. Here the
 * events are posted when Fantasy has added a world ({@code mixin.fantasy.FantasyWorldEventsMixin}, at the return of
 * {@code RuntimeWorldManager.add}) and before it deletes one; a world some mod already posted a load for is left alone.
 * {@code -Dcamafy.fantasyWorldEvents=false} forces it off for a run. Camafy's own modules that follow such worlds
 * ({@code compat.genesis.GenesisRuntimePlanets}) hook {@link #whenAdded} / {@link #whenDeleting}, which run whatever the
 * switch says. Since 0.1.46.
 */
public final class FantasyWorlds {
    private static final String RUNTIME_WORLD = "xyz.nucleoid.fantasy.RuntimeWorld";
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.fantasyWorldEvents"));
    private static final boolean TICK_FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.fantasyWorldsTick"));
    /** Levels a load event has been seen for (by anyone), so none gets a second. */
    private static final Set<Level> LOADED = Collections.newSetFromMap(Collections.synchronizedMap(new WeakHashMap<>()));
    private static final List<Consumer<ServerLevel>> ADDED = new CopyOnWriteArrayList<>();
    private static final List<Consumer<ServerLevel>> DELETING = new CopyOnWriteArrayList<>();

    private FantasyWorlds() {}

    public static void init(IEventBus forge) {
        forge.addListener(EventPriority.HIGHEST, true, (LevelEvent.Load e) -> {
            if (e.getLevel() instanceof Level level) LOADED.add(level);
        });
        forge.addListener(EventPriority.LOWEST, true, (LevelEvent.Unload e) -> {
            if (e.getLevel() instanceof Level level) LOADED.remove(level);
        });
    }

    /** Runs {@code hook} on the server thread whenever Fantasy has added a world. */
    public static void whenAdded(Consumer<ServerLevel> hook) {
        ADDED.add(hook);
    }

    /** Runs {@code hook} on the server thread whenever Fantasy is about to delete a world (not when the server stops). */
    public static void whenDeleting(Consumer<ServerLevel> hook) {
        DELETING.add(hook);
    }

    /**
     * Whether the level is one of Fantasy's own objects: made while the server ran, or opened by Multiworld at start for
     * a save that didn't have it yet. A world Fantasy made in an earlier session of this save is not: see
     * {@link #madeByWorldMod}.
     */
    public static boolean isRuntimeWorld(Level level) {
        for (Class<?> c = level.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            if (RUNTIME_WORLD.equals(c.getName())) return true;
        }
        return false;
    }

    /**
     * Whether a world mod made the level, in this session or an earlier one: one of Fantasy's ({@link #isRuntimeWorld}),
     * or a world in Multiworld's world list ({@link #multiworldLists}). Fantasy saves a world it made into the save's
     * dimensions, so from the next start vanilla opens it as an ordinary level before Multiworld looks for it (the owner's
     * {@code camacraft:overworld}, 2026-10-23: a plain {@code ServerLevel}, and never made a Genesis planet). Since 0.1.47.
     */
    public static boolean madeByWorldMod(Level level) {
        return isRuntimeWorld(level) || multiworldLists(level.dimension().location());
    }

    /**
     * Whether Multiworld's world list has the world: {@code config/multiworld/worlds/<namespace>/<path>.yml} in the
     * instance's config (not the save), which Multiworld reads at every start; it skips the {@code minecraft} folder.
     * Since 0.1.47.
     */
    public static boolean multiworldLists(ResourceLocation id) {
        if ("minecraft".equals(id.getNamespace())) return false;
        try {
            Path file = FMLPaths.CONFIGDIR.get().resolve("multiworld").resolve("worlds").resolve(id.getNamespace())
                    .resolve(id.getPath() + ".yml");
            return Files.isRegularFile(file);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** {@code -Dcamafy.multiworldListPerSave=false} forces {@code worlds.multiworldListPerSave} off for a run. */
    private static final boolean PER_SAVE_FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.multiworldListPerSave"));

    /**
     * Whether Multiworld should leave the world {@code id} of its list closed in this save ({@code worlds.multiworldListPerSave}):
     * the save has no folder for it ({@code dimensions/<namespace>/<path>}), so it was made in another save. Multiworld keeps
     * one list for the whole instance (its config folder) and opened every world on it in every save: the owner's test
     * worlds from one save turned up in a brand new one (2026-10-24). Called by {@code mixin.fantasy.MultiworldReopenPerSaveMixin}
     * for each world Multiworld reopens at start. Since 0.1.50.
     */
    public static boolean leaveClosedInThisSave(net.minecraft.server.MinecraftServer server, String id) {
        if (PER_SAVE_FORCED_OFF || !CamafyConfig.multiworldListPerSave() || server == null || id == null) return false;
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) return false;
        Path folder = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("dimensions")
                .resolve(rl.getNamespace()).resolve(rl.getPath());
        if (Files.isDirectory(folder)) return false;
        Camafy.LOGGER.info("[Camafy] Multiworld's list has {}, which this save doesn't (no {}): not opened here (worlds.multiworldListPerSave)",
                rl, folder);
        return true;
    }

    /** Fantasy has added {@code level} to the server. */
    public static void added(ServerLevel level) {
        worldsChanged(level, "made");
        run(ADDED, level);
        if (FORCED_OFF || !CamafyConfig.fantasyWorldEvents() || LOADED.contains(level)) return;
        Camafy.LOGGER.info("[Camafy] Fantasy made world {}: posting its level load event (worlds.fantasyWorldEvents)",
                level.dimension().location());
        MinecraftForge.EVENT_BUS.post(new LevelEvent.Load(level));
    }

    /** Fantasy is about to delete {@code level}. */
    public static void deleting(ServerLevel level) {
        run(DELETING, level);
        if (FORCED_OFF || !CamafyConfig.fantasyWorldEvents() || !LOADED.contains(level)) return;
        Camafy.LOGGER.info("[Camafy] Fantasy deletes world {}: posting its level unload event (worlds.fantasyWorldEvents)",
                level.dimension().location());
        MinecraftForge.EVENT_BUS.post(new LevelEvent.Unload(level));
    }

    /** Fantasy has deleted {@code level} (it is out of the server's map). */
    public static void deleted(ServerLevel level) {
        worldsChanged(level, "deleted");
    }

    /** Forge rebuilds the array of worlds it ticks, and Fantasy ticks none of them itself ({@code fantasyWorldsTick}). */
    private static void worldsChanged(ServerLevel level, String how) {
        if (TICK_FORCED_OFF || !CamafyConfig.fantasyWorldsTick()) return;
        level.getServer().markWorldsDirty();
        boolean own = untickedByFantasy(level);
        Camafy.LOGGER.info("[Camafy] Fantasy {} world {}: Forge's ticked worlds refreshed{} (worlds.fantasyWorldsTick)", how,
                level.dimension().location(), own ? ", out of Fantasy's own ticking" : "");
    }

    private static volatile boolean ownTickingUnreadable;

    /**
     * Takes {@code level} out of the worlds Multiworld's Forge port of Fantasy ticks itself ({@code Fantasy.get(server)
     * .worldManager.worldss}, ticked by its {@code FantasyInitializer} at every server tick's start); true when it was there.
     * Upstream Fantasy has no such map: nothing to do then.
     */
    private static boolean untickedByFantasy(ServerLevel level) {
        if (ownTickingUnreadable) return false;
        try {
            Object fantasy = Class.forName("xyz.nucleoid.fantasy.Fantasy").getMethod("get", MinecraftServer.class).invoke(null, level.getServer());
            Object manager = fantasy.getClass().getField("worldManager").get(fantasy);
            java.lang.reflect.Field field = manager.getClass().getDeclaredField("worldss");
            field.setAccessible(true);
            Object worlds = field.get(manager);
            return worlds instanceof java.util.Map<?, ?> map && map.remove(level.dimension()) != null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            ownTickingUnreadable = true;
            Camafy.LOGGER.info("[Camafy] Fantasy keeps no worlds of its own to tick here ({})", e.toString());
            return false;
        }
    }

    private static void run(List<Consumer<ServerLevel>> hooks, ServerLevel level) {
        for (Consumer<ServerLevel> hook : hooks) {
            try {
                hook.accept(level);
            } catch (RuntimeException e) {
                Camafy.LOGGER.warn("[Camafy] a hook for Fantasy world {} failed", level.dimension().location(), e);
            }
        }
    }
}
