package net.camacraft.camafy.client.texture;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.texture.Recolouring.Picture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraftforge.event.AddPackFindersEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Textures made on each client from other mods' own art, recoloured to another material (0.1.107; switch
 * {@code -Dcamafy.recolours=false}).
 *
 * <p>The pack gives Weaponworks' weapons and the Aether's gloves to materials those mods don't make them in (black
 * opal, the Undergarden's metals and the rest, registered by the pack's KubeJS scripts). Their pictures should be
 * Weaponworks' and the Aether's own, in each material's colours: this makes them, on every resource reload, from the
 * textures in the installed jars, so the pack carries a table and no copies of anyone's art.</p>
 *
 * <p>The table is {@code config/camafy-recolours.json} (written by the pack's generator,
 * {@code TESTING/tools/weaponry/generate.py}):</p>
 * <ul>
 *   <li>{@code sets}: name to a list of pairs {@code [picture, the same picture in another material]}; the colours of
 *       the first that change between the two are the material's (see {@link Recolouring#materialColours}).</li>
 *   <li>{@code palettes}: name to {@code {"from": [textures], "exclude_from": [textures]}}, a material's shades from
 *       its own pictures, or {@code {"colours": ["#rrggbb", ...]}}.</li>
 *   <li>{@code textures}: {@code {"output", "source", "set", "palette"}}: the texture made (a name as models write it,
 *       {@code kubejs:item/weaponry/black_opal_katana}), the picture it is made from, whose material colours the set
 *       names, and the shades they become.</li>
 * </ul>
 * <p>A texture whose source or palette is missing is left out and logged once. {@code -Dcamafy.recoloursDump=<dir>}
 * writes every made texture there as a PNG, to look at.</p>
 */
public final class Recolours {
    private static final String SWITCH = "camafy.recolours";
    private static final String TABLE = "camafy-recolours.json";

    /** What the last reload made, for the log and for tests. */
    public static volatile int lastCount;
    public static volatile int lastMissing;
    public static volatile long lastMillis;

    private static final Set<String> warned = Collections.synchronizedSet(new HashSet<>());

    private Recolours() {}

    public static void init(IEventBus modBus) {
        if (!enabled()) return;
        modBus.addListener(Recolours::addPack);
    }

    private static boolean enabled() {
        return !"false".equalsIgnoreCase(System.getProperty(SWITCH));
    }

    static Path table() {
        return FMLPaths.CONFIGDIR.get().resolve(TABLE);
    }

    private static void addPack(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.CLIENT_RESOURCES) return;
        if (!Files.isRegularFile(table())) return; // nothing to make
        // hidden: always on and not listed among the packs a player sorts (as each mod's own resources are)
        Pack.Info info = new Pack.Info(Component.literal("Textures recoloured from other mods' own"), 15, 15, FeatureFlagSet.of(), true);
        Pack pack = Pack.create("builtin/camafy_recolours", Component.literal("Camafy: recoloured textures"), true,
                RecolourPackResources::new, info, PackType.CLIENT_RESOURCES, Pack.Position.BOTTOM, false, PackSource.BUILT_IN);
        event.addRepositorySource(consumer -> consumer.accept(pack));
    }

    static void warnOnce(String message) {
        if (warned.add(message)) Camafy.LOGGER.warn("Recoloured textures: {}", message);
    }

    /** Every texture of the table, as PNG files of the pack ({@code <ns>:textures/<path>.png}). */
    static Map<ResourceLocation, byte[]> make() {
        long start = System.nanoTime();
        Map<ResourceLocation, byte[]> files = new LinkedHashMap<>();
        // read again on every reload, so the switch can be turned for a measurement without a restart
        if (!enabled()) {
            lastCount = 0;
            lastMissing = 0;
            lastMillis = 0;
            return files;
        }
        JsonObject table;
        try (Reader in = Files.newBufferedReader(table(), StandardCharsets.UTF_8)) {
            table = JsonParser.parseReader(in).getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            Camafy.LOGGER.warn("Recoloured textures: {} could not be read, none are made", table(), e);
            return files;
        }
        TextureFiles reader = new TextureFiles();
        Map<String, Set<Integer>> sets = new HashMap<>();
        Map<String, List<Integer>> palettes = new HashMap<>();
        Map<String, Map<Integer, Integer>> mappings = new HashMap<>();
        int missing = 0;
        JsonArray textures = table.has("textures") ? table.getAsJsonArray("textures") : new JsonArray();
        for (JsonElement element : textures) {
            String output = "?";
            try {
                JsonObject entry = element.getAsJsonObject();
                output = entry.get("output").getAsString();
                Optional<Picture> source = reader.picture(new ResourceLocation(entry.get("source").getAsString()));
                if (source.isEmpty()) {
                    missing++;
                    warnOnce(output + ": its source " + entry.get("source").getAsString() + " is in no mod");
                    continue;
                }
                // one step ("set", "palette") or several ("steps": [{"set", "palette"}, ...]): the material, a handle
                JsonArray steps = new JsonArray();
                if (entry.has("steps")) steps = entry.getAsJsonArray("steps");
                else steps.add(entry);
                Map<Integer, Integer> mapping = new HashMap<>();
                String lacking = null;
                for (JsonElement s : steps) {
                    JsonObject step = s.getAsJsonObject();
                    String setName = step.get("set").getAsString();
                    String paletteName = step.get("palette").getAsString();
                    Set<Integer> set = sets.computeIfAbsent(setName, n -> materialSet(table, n, reader, new HashSet<>()));
                    List<Integer> palette = palettes.computeIfAbsent(paletteName, n -> palette(table, n, reader));
                    if (set.isEmpty() || palette.isEmpty()) {
                        lacking = set.isEmpty() ? "the set " + setName : "the palette " + paletteName;
                        break;
                    }
                    mapping.putAll(mappings.computeIfAbsent(setName + "|" + paletteName, k -> Recolouring.mapping(set, palette)));
                }
                if (lacking != null) {
                    missing++;
                    warnOnce(output + ": " + lacking + " has no colours");
                    continue;
                }
                ResourceLocation name = new ResourceLocation(output);
                ResourceLocation file = new ResourceLocation(name.getNamespace(), "textures/" + name.getPath() + ".png");
                files.put(file, TextureFiles.png(Recolouring.apply(source.get(), mapping)));
            } catch (IOException | RuntimeException e) {
                missing++;
                warnOnce(output + ": " + e);
            }
        }
        lastCount = files.size();
        lastMissing = missing;
        lastMillis = (System.nanoTime() - start) / 1_000_000L;
        Camafy.LOGGER.info("Recoloured textures: made {} of {} in {} ms ({} left out; -D{}=false turns them off)",
                files.size(), textures.size(), lastMillis, missing, SWITCH);
        dump(files);
        return files;
    }

    /**
     * A set: a list of pairs, or {@code {"pairs": [...], "minus": [set names]}} (a handle's colours are those that
     * change between diamond and netherite art, less the diamond material's own).
     */
    private static Set<Integer> materialSet(JsonObject table, String name, TextureFiles reader, Set<String> seen) {
        JsonObject sets = table.getAsJsonObject("sets");
        if (sets == null || !sets.has(name) || !seen.add(name)) {
            warnOnce(sets != null && sets.has(name) ? "the set " + name + " subtracts itself" : "no set named " + name);
            return Set.of();
        }
        JsonElement spec = sets.get(name);
        JsonArray pairsJson = spec.isJsonArray() ? spec.getAsJsonArray() : spec.getAsJsonObject().getAsJsonArray("pairs");
        List<Picture[]> pairs = new ArrayList<>();
        for (JsonElement pair : pairsJson) {
            JsonArray two = pair.getAsJsonArray();
            Optional<Picture> a = reader.picture(new ResourceLocation(two.get(0).getAsString()));
            Optional<Picture> b = reader.picture(new ResourceLocation(two.get(1).getAsString()));
            if (a.isPresent() && b.isPresent()) pairs.add(new Picture[]{a.get(), b.get()});
        }
        Set<Integer> colours = new HashSet<>(Recolouring.materialColours(pairs));
        if (spec.isJsonObject() && spec.getAsJsonObject().has("minus")) {
            for (JsonElement other : spec.getAsJsonObject().getAsJsonArray("minus")) {
                colours.removeAll(materialSet(table, other.getAsString(), reader, seen));
            }
        }
        return colours;
    }

    private static List<Integer> palette(JsonObject table, String name, TextureFiles reader) {
        JsonObject palettes = table.getAsJsonObject("palettes");
        if (palettes == null || !palettes.has(name)) {
            warnOnce("no palette named " + name);
            return List.of();
        }
        JsonObject spec = palettes.getAsJsonObject(name);
        if (spec.has("colours")) {
            List<Integer> colours = new ArrayList<>();
            for (JsonElement c : spec.getAsJsonArray("colours")) colours.add(Integer.parseInt(c.getAsString().replace("#", ""), 16) & 0xFFFFFF);
            colours.sort((x, y) -> Double.compare(Recolouring.luminance(x), Recolouring.luminance(y)));
            return colours;
        }
        List<Picture> pictures = new ArrayList<>();
        for (JsonElement t : spec.getAsJsonArray("from")) reader.picture(new ResourceLocation(t.getAsString())).ifPresent(pictures::add);
        Set<Integer> exclude = new HashSet<>();
        if (spec.has("exclude_from")) {
            for (JsonElement t : spec.getAsJsonArray("exclude_from")) {
                reader.picture(new ResourceLocation(t.getAsString())).ifPresent(p -> {
                    for (int px : p.pixels) if (Recolouring.alpha(px) > 0) exclude.add(Recolouring.rgb(px));
                });
            }
        }
        return Recolouring.palette(pictures, exclude);
    }

    private static void dump(Map<ResourceLocation, byte[]> files) {
        String dir = System.getProperty("camafy.recoloursDump");
        if (dir == null || dir.isBlank()) return;
        try {
            Path root = Path.of(dir);
            for (Map.Entry<ResourceLocation, byte[]> e : files.entrySet()) {
                Path p = root.resolve(e.getKey().getNamespace()).resolve(e.getKey().getPath());
                Files.createDirectories(p.getParent());
                Files.write(p, e.getValue());
            }
        } catch (IOException | RuntimeException e) {
            Camafy.LOGGER.warn("Recoloured textures could not be written to {}", dir, e);
        }
    }
}
