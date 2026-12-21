package net.camacraft.camafy.compat.thirst.purity;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.thirst.Thirst;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Water purity by place (patch {@code water_purity_by_place}, {@code config/camafy-waterpurity.json}): the purity
 * Thirst Was Taken gives the water of the world follows rules a pack maker writes per dimension, dimension kind,
 * biome, biome tag and height ({@link WaterPurityRules}). Thirst Was Taken 1.4 decides a water block's purity in one
 * place, {@code WaterPurity.getBlockPurity(Level, BlockPos)}, from the height alone (a step cleaner below Y 48 in every
 * dimension) and from whether the block flows; drinking by hand, bottles, bowls, buckets, dispensers and Create's
 * pipes and hose pulleys all ask it. Camafy's mixin {@code mixin.thirst.WaterPurityPlaceMixin} passes each answer
 * for a block of water through {@link #adjust}: the first rule that fits the place decides, and without one the mod's
 * answer stands. Water already in a bottle, a bucket, a tank or a cauldron keeps the purity it was given.
 *
 * <p>Cheap: the rules that fit a dimension and biome are worked out once per pair and kept; an answer is a biome
 * lookup in chunks that are loaded (never a chunk load, never a wait for one being generated) and a walk over those
 * few rules. Nothing runs per tick. A block of water on a Valkyrien Skies ship is judged where the ship is, not where
 * its blocks are kept. Both sides read the file: the server decides, a client only predicts what its click will give.
 *
 * @since 0.1.154
 */
public final class WaterPurityByPlace {
    public static final String PATCH = "water_purity_by_place";
    public static final String FILE = "camafy-waterpurity.json";

    private static volatile WaterPurityRules rules;
    /** The rules that fit a dimension and a biome, in file order (their heights are judged per answer). */
    private static final Map<Key, WaterPurityRules.Rule[]> BY_PLACE = new ConcurrentHashMap<>();
    private static final WaterPurityRules.Rule[] NO_RULES = new WaterPurityRules.Rule[0];
    /** Set while Camafy asks the mod for its own answer (the command), so that answer comes back unchanged. */
    private static final ThreadLocal<Boolean> RAW = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private record Key(ResourceKey<Level> dimension, ResourceKey<Biome> biome) {}

    /** What {@link #explain} found at a place. */
    public record Answer(@Nullable Holder<Biome> biome, @Nullable WaterPurityRules.Rule rule, int y) {}

    private WaterPurityByPlace() {}

    /** Called once from Camafy's mod constructor. */
    public static void init(IEventBus forge) {
        forge.addListener((TagsUpdatedEvent e) -> BY_PLACE.clear()); // a biome tag may have changed
        WaterPurityCommand.init(forge);
        SkyrootBuckets.init(forge); // patch thirst_skyroot_bucket
    }

    /** Whether the patch is on, Thirst Was Taken is there and the file has a rule. */
    public static boolean active() {
        return Patches.isOn(PATCH) && !rules().isEmpty();
    }

    // ---- the file ---------------------------------------------------------------------------------------------------

    public static WaterPurityRules rules() {
        WaterPurityRules r = rules;
        if (r != null) return r;
        synchronized (WaterPurityByPlace.class) {
            if (rules == null) rules = load();
            return rules;
        }
    }

    /** Reads the file again ({@code /waterpurity reload}). */
    public static WaterPurityRules reload() {
        synchronized (WaterPurityByPlace.class) {
            rules = load();
            BY_PLACE.clear();
            return rules;
        }
    }

    private static WaterPurityRules load() {
        Path file = FMLPaths.CONFIGDIR.get().resolve(FILE);
        try {
            if (!Files.exists(file)) Files.writeString(file, defaultFile(), StandardCharsets.UTF_8);
            WaterPurityRules read = WaterPurityRules.parse(Files.readString(file, StandardCharsets.UTF_8));
            for (String problem : read.problems()) Camafy.LOGGER.warn("[Camafy] water purity: {} left out, {}", FILE, problem);
            Camafy.LOGGER.info("[Camafy] water purity by place: {} rule(s) from {}", read.rules().size(), FILE);
            return read;
        } catch (IOException | RuntimeException ex) {
            Camafy.LOGGER.warn("[Camafy] water purity: {} cannot be read, water is as Thirst Was Taken decides: {}", FILE, ex.toString());
            return WaterPurityRules.EMPTY;
        }
    }

    static String defaultFile() {
        return "{\n"
                + "  \"_about\": \"What purity the water of a place has, for Thirst Was Taken (0 dirty, 1 slightly_dirty, 2 acceptable, 3 purified). "
                + "A rule says where: \\\"dimensions\\\" (ids, * wildcards, type:<dimension type>, kind:overworld|nether|end|other), "
                + "\\\"biomes\\\" (ids with * wildcards, or #namespace:tag), \\\"above_y\\\", \\\"below_y\\\"; and what, one of: "
                + "\\\"purity\\\" (this purity, still or running), \\\"still\\\" (still water has this purity, running water is the mod's step cleaner), "
                + "\\\"shift\\\" (the mod's own answer, so many steps cleaner or dirtier). The first rule that fits decides; without one the mod decides. "
                + "Only water taken from the world is judged: what is in a bottle, bucket, tank or cauldron keeps its purity. "
                + "/waterpurity shows the rule where you stand, /waterpurity reload reads this file again. "
                + "Example: {\\\"dimensions\\\": [\\\"aether:the_aether\\\"], \\\"purity\\\": \\\"purified\\\"}\",\n"
                + "  \"rules\": [\n  ]\n"
                + "}\n";
    }

    /** For tests: uses these rules in place of the file's (null reads the file again on the next question). */
    public static void useRulesForTest(@Nullable WaterPurityRules replacement) {
        synchronized (WaterPurityByPlace.class) {
            rules = replacement;
            BY_PLACE.clear();
        }
    }

    // ---- answers ----------------------------------------------------------------------------------------------------

    /**
     * The purity of the water block at {@code pos}, given the mod's own answer for it. Anything that is not water in
     * the world (a cauldron, another liquid) keeps the mod's answer. Called on both sides, from the mod's own code.
     */
    public static int adjust(Level level, BlockPos pos, int modPurity) {
        if (level == null || pos == null || RAW.get() || !active()) return modPurity;
        FluidState fluid = level.getFluidState(pos);
        if (!fluid.is(FluidTags.WATER)) return modPurity;
        Answer answer = explain(level, pos);
        if (answer.rule() == null) return modPurity;
        return answer.rule().apply(modPurity, !fluid.isSource(), Thirst.runningWaterBonus());
    }

    /** The biome and the rule that holds at a block (the rule is null where none fits). Loads no chunk. */
    public static Answer explain(Level level, BlockPos pos) {
        BlockPos place = worldPlace(level, pos);
        Holder<Biome> biome = biomeAt(level, place);
        int y = place.getY();
        for (WaterPurityRules.Rule r : candidates(level, biome)) {
            if (r.fitsHeight(y)) return new Answer(biome, r, y);
        }
        return new Answer(biome, null, y);
    }

    /** The mod's own answer for a block, without the rules (-1 without the mod). */
    public static int modAnswer(Level level, BlockPos pos) {
        RAW.set(Boolean.TRUE);
        try {
            return Thirst.waterPurityAt(level, pos).orElse(-1);
        } finally {
            RAW.set(Boolean.FALSE);
        }
    }

    private static WaterPurityRules.Rule[] candidates(Level level, @Nullable Holder<Biome> biome) {
        WaterPurityRules all = rules();
        ResourceKey<Biome> biomeKey = biome == null ? null : biome.unwrapKey().orElse(null);
        if (biomeKey == null) return fitting(all, level, biome); // unknown or unregistered biome: not kept
        Key key = new Key(level.dimension(), biomeKey);
        WaterPurityRules.Rule[] cached = BY_PLACE.get(key);
        if (cached == null) {
            cached = fitting(all, level, biome);
            BY_PLACE.put(key, cached);
        }
        return cached;
    }

    private static WaterPurityRules.Rule[] fitting(WaterPurityRules all, Level level, @Nullable Holder<Biome> biome) {
        List<WaterPurityRules.Rule> out = new ArrayList<>(2);
        for (WaterPurityRules.Rule r : all.rules()) {
            if (r.fitsDimension(level.dimension(), level.dimensionTypeId()) && r.fitsBiome(biome)) out.add(r);
        }
        return out.isEmpty() ? NO_RULES : out.toArray(new WaterPurityRules.Rule[0]);
    }

    /** A block of a ship lies in the shipyard: its place is where the ship is. */
    private static BlockPos worldPlace(Level level, BlockPos pos) {
        try {
            ShipRef ship = Ships.managing(level, pos);
            if (ship != null) {
                Vec3 world = ship.toWorld(Vec3.atCenterOf(pos));
                if (world != null) return BlockPos.containing(world);
            }
        } catch (RuntimeException | LinkageError ignored) {
            // no ships, or a ship that is going away: the block's own position
        }
        return pos;
    }

    /**
     * The biome at a block as the game shows it (F3), read from chunks that are loaded now: never a chunk load and
     * never a wait for a chunk being generated. Null where the block's own chunk is not loaded.
     */
    @Nullable
    private static Holder<Biome> biomeAt(Level level, BlockPos pos) {
        int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
        LevelChunk home = level.getChunkSource().getChunkNow(cx, cz);
        if (home == null) return null;
        try {
            return level.getBiomeManager().withDifferentSource((qx, qy, qz) -> {
                int x = QuartPos.toSection(qx), z = QuartPos.toSection(qz);
                LevelChunk chunk = x == cx && z == cz ? home : level.getChunkSource().getChunkNow(x, z);
                return (chunk == null ? home : chunk).getNoiseBiome(qx, qy, qz);
            }).getBiome(pos);
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
