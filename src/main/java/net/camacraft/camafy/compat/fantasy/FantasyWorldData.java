package net.camacraft.camafy.compat.fantasy;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.level.storage.WritableLevelData;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * A Fantasy world keeps its own level data ({@code worlds.fantasyWorldsKeepTheirData}). Nucleoid's Fantasy (Multiworld's
 * worlds) gives each world a {@code RuntimeWorldProperties}: its seed, its own time and weather, its game rules; and
 * {@code RuntimeWorld.getSeed} casts the level's data to it without looking. The Sift 1.1.1 ({@code SiftLevelDataMixin},
 * at the end of {@code ServerLevel}'s constructor) puts its own {@code SiftLevelState$LevelData} round the data of every
 * world but the overworld, a wrapper that drops time changes outside its own dimension and keeps one weather for all of
 * them; Blueprint then asks the new world for its seed from the same constructor, and Fantasy's cast threw: every
 * {@code /mw create} and {@code /planet create} failed with an InvocationTargetException (the owner's main pack,
 * 2026-10-24). Here, when a Fantasy world's data isn't Fantasy's own but wraps it ({@link DerivedLevelData}, any depth),
 * the world is given its own data back, at the first {@code getSeed} and at the end of its constructor
 * ({@code mixin.fantasy.RuntimeWorldDataMixin}); the wrapping mod's dimension is never a Fantasy world, so it keeps its
 * wrapper. {@code -Dcamafy.fantasyWorldsKeepTheirData=false} forces it off for a run. Since 0.1.50.
 */
public final class FantasyWorldData {
    private static final String PROPERTIES = "xyz.nucleoid.fantasy.RuntimeWorldProperties";
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.fantasyWorldsKeepTheirData"));
    private static final Set<Level> TOLD = Collections.newSetFromMap(Collections.synchronizedMap(new WeakHashMap<>()));
    private static Field levelData, serverLevelData, wrapped;
    private static boolean broken;

    private FantasyWorldData() {}

    /** Gives the Fantasy world {@code level} its own data back if another mod has wrapped it. */
    public static void keep(ServerLevel level) {
        if (FORCED_OFF || broken || !CamafyConfig.fantasyWorldsKeepTheirData()) return;
        try {
            if (levelData == null) findFields();
            Object data = levelData.get(level);
            if (data == null || isFantasys(data)) return;
            Object own = unwrap(data);
            if (own == null) {
                if (TOLD.add(level)) Camafy.LOGGER.warn("[Camafy] Fantasy world {} has data of {} that holds none of Fantasy's;"
                        + " left as it is (worlds.fantasyWorldsKeepTheirData)", level.dimension().location(), data.getClass().getName());
                return;
            }
            levelData.set(level, own);
            serverLevelData.set(level, own);
            if (TOLD.add(level)) Camafy.LOGGER.info("[Camafy] Fantasy world {}: another mod had put {} round its data; given back,"
                    + " so it keeps its own seed, time and weather (worlds.fantasyWorldsKeepTheirData)",
                    level.dimension().location(), data.getClass().getName());
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            Camafy.LOGGER.warn("[Camafy] couldn't give a Fantasy world its own data back; stood down (worlds.fantasyWorldsKeepTheirData)", e);
        }
    }

    private static boolean isFantasys(Object data) {
        return PROPERTIES.equals(data.getClass().getName());
    }

    /** Fantasy's data inside {@code data}, through any number of {@link DerivedLevelData} wrappers, or null. */
    private static Object unwrap(Object data) throws IllegalAccessException {
        for (int depth = 0; depth < 8 && data instanceof DerivedLevelData; depth++) {
            data = wrapped.get(data);
            if (data != null && isFantasys(data)) return data;
        }
        return null;
    }

    /** The three fields, each the only one of its type in its class (names differ between mappings). */
    private static void findFields() throws NoSuchFieldException {
        levelData = only(Level.class, WritableLevelData.class);
        serverLevelData = only(ServerLevel.class, ServerLevelData.class);
        wrapped = only(DerivedLevelData.class, ServerLevelData.class);
    }

    private static Field only(Class<?> owner, Class<?> type) throws NoSuchFieldException {
        Field found = null;
        for (Field f : owner.getDeclaredFields()) {
            if (f.getType() != type || java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            if (found != null) throw new NoSuchFieldException("two " + type.getSimpleName() + " fields in " + owner.getName());
            found = f;
        }
        if (found == null) throw new NoSuchFieldException("no " + type.getSimpleName() + " field in " + owner.getName());
        found.setAccessible(true);
        return found;
    }
}
