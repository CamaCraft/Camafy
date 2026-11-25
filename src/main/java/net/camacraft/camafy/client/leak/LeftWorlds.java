package net.camacraft.camafy.client.leak;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.world.level.Level;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Map;

/**
 * Patch {@code client_worlds_released} (0.1.121): a world the client leaves (a server left, a hop to another server of
 * the network, a dimension changed) is let go of by the mods that held it for the rest of the session. Found with a
 * heap dump of the main pack's client after three hops between two servers (harness {@code net_jei}): every world left
 * stayed reachable, with its player and connection, through
 * <ul>
 *   <li>Valkyrien Skies 2.4.11: a ship-load listener per world's entity storage, and two packet handlers and a listener
 *   per connection, never unregistered ({@code compat.vs.impl.ClientShipListeners} and two mixins take them back);</li>
 *   <li>Point Blank 2.2: its recipe lookups memoised by world ({@code PointBlankRecipe.levelRecipesById} and
 *   {@code levelRecipesByItem}, {@code Util.memoize}: a map keyed by every world it was asked about): the world's
 *   entries are dropped when it unloads (asked again, they are made again);</li>
 *   <li>Sound Physics Perfected 1.17: its maps from a playing sound to its muffled copy
 *   ({@code RaycastingHelper.soundInstanceMap}, {@code soundPermInstanceMap}) lose an entry only when that one sound is
 *   stopped, not when the game stops every sound on leaving a world, and an entity's sound holds the entity (a rope
 *   slide's, the player): on each login the entries of sounds no longer playing are dropped.</li>
 * </ul>
 * Each part only with that mod in the version it was found in; {@code -Dcamafy.clientWorldsReleased=false} turns it off.
 */
public final class LeftWorlds {
    private static final boolean SWITCH = !"false".equals(System.getProperty("camafy.clientWorldsReleased"));
    private static boolean vs;
    private static boolean resolved;
    private static Field[] pointBlankMemos = new Field[0];
    private static Map<?, ?>[] soundMaps = new Map<?, ?>[0];
    private static int memoEntriesDropped;
    private static int soundEntriesDropped;

    private LeftWorlds() {}

    /** Whether the patch is on (its id and its switch). */
    public static boolean on() {
        return SWITCH && Patches.isOn("client_worlds_released");
    }

    public static void init(IEventBus forge) {
        if (!on()) return;
        vs = ModPresence.isLoaded("valkyrienskies") && versionStarts("valkyrienskies", "2.4.11");
        forge.addListener((LevelEvent.Unload e) -> {
            if (e.getLevel() instanceof ClientLevel level) left(level);
        });
        forge.addListener((ClientPlayerNetworkEvent.LoggingIn e) -> joined());
    }

    /** The other mods' fields, found the first time a world is left or joined (never while mods are constructed). */
    private static void resolve() {
        if (resolved) return;
        resolved = true;
        if (versionStarts("pointblank", "2.2")) pointBlankMemos = staticFields("com.vicmatskiv.pointblank.crafting.PointBlankRecipe", "levelRecipesById", "levelRecipesByItem");
        if (versionStarts("sound_physics_perfected", "1.17")) {
            Field[] f = staticFields("com.redsmods.sound_physics_perfected.RaycastingHelper", "soundInstanceMap", "soundPermInstanceMap");
            Map<?, ?>[] maps = new Map<?, ?>[f.length];
            int n = 0;
            for (Field field : f) {
                try {
                    if (field.get(null) instanceof Map<?, ?> m) maps[n++] = m;
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                }
            }
            soundMaps = java.util.Arrays.copyOf(maps, n);
        }
        Camafy.LOGGER.info("[Camafy] worlds left on the client are let go: Valkyrien Skies {}, Point Blank {}, Sound Physics Perfected {}",
                vs ? "yes" : "no", pointBlankMemos.length > 0 ? "yes" : "no", soundMaps.length > 0 ? "yes" : "no");
    }

    /** A client world unloads (left, or a dimension changed). */
    private static void left(Level level) {
        resolve();
        if (vs) net.camacraft.camafy.compat.vs.impl.ClientShipListeners.release(level);
        for (Field f : pointBlankMemos) {
            Map<?, ?> cache = memoCache(f);
            if (cache != null && cache.remove(level) != null) memoEntriesDropped++;
        }
    }

    /** A new session's world: whatever an unload missed, and the sounds of the worlds left. */
    private static void joined() {
        resolve();
        Minecraft mc = Minecraft.getInstance();
        if (vs) net.camacraft.camafy.compat.vs.impl.ClientShipListeners.releaseAllBut(mc.level);
        for (Field f : pointBlankMemos) {
            Map<?, ?> cache = memoCache(f);
            if (cache != null) memoEntriesDropped += removeOtherWorlds(cache, mc.level);
        }
        for (Map<?, ?> m : soundMaps) {
            try {
                int before = m.size();
                m.keySet().removeIf(k -> !(k instanceof SoundInstance s) || !mc.getSoundManager().isActive(s));
                soundEntriesDropped += before - m.size();
            } catch (RuntimeException e) {
                Camafy.LOGGER.debug("[Camafy] Sound Physics Perfected's sound maps couldn't be pruned: {}", e.toString());
            }
        }
    }

    private static int removeOtherWorlds(Map<?, ?> cache, @Nullable Level current) {
        int before = cache.size();
        cache.keySet().removeIf(k -> k instanceof ClientLevel && k != current);
        return before - cache.size();
    }

    /** The map inside a {@code Util.memoize} function (its one map field). */
    private static @Nullable Map<?, ?> memoCache(Field holder) {
        try {
            Object fn = holder.get(null);
            if (fn == null) return null;
            for (Field f : fn.getClass().getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || !Map.class.isAssignableFrom(f.getType())) continue;
                f.setAccessible(true);
                return (Map<?, ?>) f.get(fn);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            Camafy.LOGGER.debug("[Camafy] a memo of {} couldn't be read: {}", holder.getName(), e.toString());
        }
        return null;
    }

    private static Field[] staticFields(String className, String... names) {
        java.util.List<Field> out = new java.util.ArrayList<>();
        try {
            Class<?> c = Class.forName(className);
            for (String name : names) {
                try {
                    Field f = c.getDeclaredField(name);
                    if (!Modifier.isStatic(f.getModifiers())) continue;
                    f.setAccessible(true);
                    out.add(f);
                } catch (NoSuchFieldException ignored) {
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Camafy.LOGGER.debug("[Camafy] {} isn't there: {}", className, e.toString());
        }
        return out.toArray(new Field[0]);
    }

    private static boolean versionStarts(String modId, String prefix) {
        return ModList.get().getModContainerById(modId).map(c -> c.getModInfo().getVersion().toString().startsWith(prefix)).orElse(false);
    }

    /** For the harness: memo entries and sound entries dropped so far. */
    public static int memoEntriesDropped() {
        return memoEntriesDropped;
    }

    public static int soundEntriesDropped() {
        return soundEntriesDropped;
    }
}
