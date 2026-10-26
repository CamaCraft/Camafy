package net.camacraft.camafy.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.ObjectList;
import net.camacraft.camafy.Camafy;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Worlds taken out of a save for good (Camafy's {@code /planet delete}). A world that Fantasy made this session goes when
 * Multiworld deletes it; one vanilla reopened from {@code level.dat} (made in an earlier session) can't be unloaded while the
 * server runs, and Multiworld's {@code /mw delete} does nothing to it. So the world is noted in
 * {@code <save>/camafy/removed_worlds.json}, and at the next start, before the worlds load, Camafy takes it out of the save's
 * dimension registry (so it isn't loaded, and {@code level.dat} is saved without it), deletes its folder
 * ({@code dimensions/<namespace>/<path>}), and Multiworld's list entry for it unless another save of the instance has a world
 * of that id (the list is the instance's, shared by every save). Since 0.1.50.
 */
public final class WorldRemovals {
    private WorldRemovals() {
    }

    public static void init(IEventBus forge) {
        forge.addListener(EventPriority.HIGHEST, (ServerAboutToStartEvent e) -> removeNoted(e.getServer()));
    }

    /** Notes that the world {@code id} goes at the next start. */
    public static void schedule(MinecraftServer server, ResourceLocation id) {
        Path file = file(server);
        try {
            JsonArray list = read(file);
            for (var e : list) if (e.getAsString().equals(id.toString())) return;
            list.add(id.toString());
            Files.createDirectories(file.getParent());
            Files.writeString(file, list.toString(), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] couldn't note {} for removal in {}", id, file, e);
        }
    }

    private static Path file(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("camafy").resolve("removed_worlds.json");
    }

    private static JsonArray read(Path file) throws IOException {
        if (!Files.exists(file)) return new JsonArray();
        return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonArray();
    }

    private static void removeNoted(MinecraftServer server) {
        Path file = file(server);
        JsonArray list;
        try {
            list = read(file);
        } catch (IOException | RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] {} doesn't read; no worlds removed", file, e);
            return;
        }
        if (list.isEmpty()) return;
        Registry<LevelStem> stems = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM);
        for (var e : list) {
            ResourceLocation id = ResourceLocation.tryParse(e.getAsString());
            if (id == null || "minecraft".equals(id.getNamespace()) && List.of("overworld", "the_nether", "the_end").contains(id.getPath())) continue;
            boolean stem = stems.containsKey(id) && removeEntry(stems, id);
            boolean folder = deleteTree(server.getWorldPath(LevelResource.ROOT).resolve("dimensions").resolve(id.getNamespace()).resolve(id.getPath()));
            boolean listed = false;
            // the list is the instance's, shared by every save: its entry goes unless another save has a world of this id
            if (!otherSaveHas(server, id)) try {
                listed = Files.deleteIfExists(FMLPaths.CONFIGDIR.get().resolve("multiworld").resolve("worlds").resolve(id.getNamespace())
                        .resolve(id.getPath() + ".yml"));
            } catch (IOException | RuntimeException ignored) {
                // the list entry stays; worlds.multiworldListPerSave keeps it closed here all the same
            }
            Camafy.LOGGER.info("[Camafy] world {} removed from this save (/planet delete): dimension entry {}, folder {}, Multiworld's list {}",
                    id, stem ? "dropped" : "not there", folder ? "deleted" : "not there", listed ? "entry deleted" : "had none");
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // read again next start: every step above finds nothing left to do
        }
    }

    /**
     * Multiworld's list entry for {@code id} deleted now, unless another save of the instance has a world of that id (a
     * world Multiworld deleted at once: nothing is left for the next start to do for it). True when it went.
     */
    public static boolean forgetListEntry(MinecraftServer server, ResourceLocation id) {
        if (otherSaveHas(server, id)) return false;
        try {
            return Files.deleteIfExists(FMLPaths.CONFIGDIR.get().resolve("multiworld").resolve("worlds").resolve(id.getNamespace())
                    .resolve(id.getPath() + ".yml"));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** Whether another save beside this one (the instance's saves folder) has a world {@code id}: its folder under dimensions. */
    private static boolean otherSaveHas(MinecraftServer server, ResourceLocation id) {
        Path self = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        Path saves = self.getParent();
        if (saves == null || !Files.isDirectory(saves)) return false;
        try (Stream<Path> list = Files.list(saves)) {
            for (Path save : (Iterable<Path>) list::iterator) {
                if (save.normalize().equals(self)) continue;
                if (Files.isDirectory(save.resolve("dimensions").resolve(id.getNamespace()).resolve(id.getPath()))) return true;
            }
        } catch (IOException e) {
            return true;
        }
        return false;
    }

    private static boolean deleteTree(Path dir) {
        if (!Files.isDirectory(dir)) return false;
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) walk.sorted(Comparator.reverseOrder())::iterator) Files.deleteIfExists(p);
            return true;
        } catch (IOException e) {
            Camafy.LOGGER.warn("[Camafy] couldn't delete all of {}", dir, e);
            return false;
        }
    }

    /**
     * Takes {@code id} out of a registry that is frozen (Forge's {@code MappedRegistry}), the counterpart of a live insert:
     * out of its maps by location, key and value, out of its id list (the ids after it move down one), its ordered
     * holders dropped to be rebuilt. The maps are told apart by what they hold, not by name (production names are SRG).
     * False when the registry isn't one or doesn't have it.
     */
    @SuppressWarnings("unchecked")
    public static boolean removeEntry(Registry<?> registry, ResourceLocation id) {
        if (!(registry instanceof MappedRegistry<?> mapped)) return false;
        synchronized (registry) {
            Object value = registry.get(id);
            if (value == null) return false;
            ResourceKey<?> key = ResourceKey.create((ResourceKey) registry.key(), id);
            try {
                Field byIdField = null, toIdField = null, orderedField = null;
                List<Field> maps = new ArrayList<>();
                for (Field f : MappedRegistry.class.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    f.setAccessible(true);
                    Class<?> t = f.getType();
                    if (ObjectList.class.isAssignableFrom(t)) byIdField = f;
                    else if (Object2IntMap.class.isAssignableFrom(t)) toIdField = f;
                    else if (t == List.class) orderedField = f;
                    else if (Map.class.isAssignableFrom(t)) maps.add(f);
                }
                if (byIdField == null || toIdField == null) return false;
                for (Field f : maps) {
                    Map<Object, Object> m = (Map<Object, Object>) f.get(mapped);
                    if (m == null) continue;
                    try {
                        m.remove(id);
                        m.remove(key);
                        m.remove(value);
                    } catch (UnsupportedOperationException ignored) {
                        // a map that can't change holds none of these
                    }
                }
                ObjectList<Object> byId = (ObjectList<Object>) byIdField.get(mapped);
                Object2IntMap<Object> toId = (Object2IntMap<Object>) toIdField.get(mapped);
                int at = -1;
                for (int i = 0; i < byId.size(); i++) {
                    if (byId.get(i) instanceof Holder<?> h && h.isBound() && h.value() == value) {
                        at = i;
                        break;
                    }
                }
                if (at >= 0) {
                    byId.remove(at);
                    toId.removeInt(value);
                    for (int i = at; i < byId.size(); i++) {
                        if (byId.get(i) instanceof Holder<?> h && h.isBound()) toId.put(h.value(), i);
                    }
                }
                if (orderedField != null) orderedField.set(mapped, null);
                return !registry.containsKey(id);
            } catch (ReflectiveOperationException | RuntimeException e) {
                Camafy.LOGGER.warn("[Camafy] couldn't take {} out of {}", id, registry.key().location(), e);
                return false;
            }
        }
    }
}
