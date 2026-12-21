package net.camacraft.camafy.gametest.thirst;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.thirst.purity.WaterPurityByPlace;
import net.camacraft.camafy.compat.thirst.purity.WaterPurityRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Water purity by place ({@link WaterPurityRules}, {@link WaterPurityByPlace}; patch {@code water_purity_by_place}):
 * the file's grammar, which rule fits a dimension, a biome and a height, what each effect gives, and the answer for
 * real blocks of water in the test world. Thirst Was Taken is not on this runtime: the mod's own answer is a number
 * the tests pass in, and its step for running water is the default 1.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class WaterPurityGameTests {
    private static final String FLOOR = "weather_floor";
    private static final String BATCH = "camafy_water_purity";

    private static final ResourceKey<Level> AETHER = ResourceKey.create(Registries.DIMENSION, new ResourceLocation("aether", "the_aether"));
    private static final ResourceKey<DimensionType> AETHER_TYPE = ResourceKey.create(Registries.DIMENSION_TYPE, new ResourceLocation("aether", "the_aether"));
    private static final ResourceKey<Level> COPY = ResourceKey.create(Registries.DIMENSION, new ResourceLocation("multiworld", "mining"));

    private static final String PACK = "{\"_about\":\"x\",\"rules\":["
            + "{\"_why\":\"always pure\",\"dimensions\":[\"aether:the_aether\",\"type:aether:the_aether\"],\"purity\":\"purified\"},"
            + "{\"dimensions\":[\"undergarden:undergarden\"],\"biomes\":[\"undergarden:*_bog\"],\"purity\":0},"
            + "{\"dimensions\":[\"undergarden:undergarden\"],\"still\":\"dirty\"},"
            + "{\"biomes\":[\"#minecraft:is_ocean\"],\"purity\":\"dirty\"},"
            + "{\"biomes\":[\"swamp\",\"minecraft:mangrove_swamp\"],\"shift\":-1},"
            + "{\"biomes\":[\"#minecraft:is_mountain\"],\"shift\":1},"
            + "{\"dimensions\":[\"kind:overworld\"],\"above_y\":100,\"shift\":1}"
            + "]}";

    @GameTest(template = FLOOR, batch = BATCH)
    public static void theFileIsReadAndBadRulesAreLeftOutWithALine(GameTestHelper helper) {
        WaterPurityRules pack = WaterPurityRules.parse(PACK);
        check(helper, pack.rules().size() == 7 && pack.problems().isEmpty(), "the pack's shape reads whole: " + pack.rules().size() + " " + pack.problems());
        WaterPurityRules bad = WaterPurityRules.parse("{\"rules\":["
                + "{\"purity\":\"clean\"},"                                  // not a purity
                + "{\"dimensions\":[\"aether:the_aether\"]},"               // no effect
                + "{\"purity\":3,\"shift\":1},"                              // two effects
                + "{\"biomes\":[\"#not a tag\"],\"purity\":3},"              // bad tag
                + "{\"dimensions\":[\"kind:moon\"],\"purity\":3},"           // bad dimension entry
                + "{\"shift\":7},"                                            // out of range
                + "7,"
                + "{\"still\":\"Slightly Dirty\"}]}");
        check(helper, bad.rules().size() == 1 && bad.problems().size() == 7, "one good rule and seven lines: " + bad.rules().size() + " " + bad.problems());
        check(helper, bad.rules().get(0).value() == WaterPurityRules.SLIGHTLY_DIRTY, "a purity by name, any case, with a space");
        check(helper, WaterPurityRules.parse("{}").isEmpty(), "a file without rules is empty");
        helper.succeed();
    }

    @GameTest(template = FLOOR, batch = BATCH)
    public static void theFirstRuleThatFitsDecides(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        WaterPurityRules pack = WaterPurityRules.parse(PACK);
        Holder<Biome> plains = biome(level, Biomes.PLAINS), swamp = biome(level, Biomes.SWAMP), ocean = biome(level, Biomes.DEEP_OCEAN),
                peaks = biome(level, Biomes.JAGGED_PEAKS), mangrove = biome(level, Biomes.MANGROVE_SWAMP);

        // the Aether by id, and a copy of it by its dimension type; whatever the biome or the height
        check(helper, purity(pack, AETHER, AETHER_TYPE, swamp, 20, 0, false) == 3, "the Aether's still water is purified");
        check(helper, purity(pack, AETHER, AETHER_TYPE, null, 120, 1, true) == 3, "the Aether's running water too, the biome unknown");
        check(helper, purity(pack, COPY, AETHER_TYPE, plains, 64, 0, false) == 3, "a world of the Aether's type");

        // the overworld and a copy of it (a kind, not an id)
        check(helper, pack.first(Level.OVERWORLD, BuiltinDimensionTypes.OVERWORLD, plains, 64) == null, "plains at sea level: no rule, the mod decides");
        check(helper, purity(pack, Level.OVERWORLD, BuiltinDimensionTypes.OVERWORLD, plains, 64, 0, false) == 0, "so the mod's answer stands");
        check(helper, purity(pack, Level.OVERWORLD, BuiltinDimensionTypes.OVERWORLD, plains, 101, 0, false) == 1, "above Y 100 a step cleaner");
        check(helper, purity(pack, Level.OVERWORLD, BuiltinDimensionTypes.OVERWORLD, plains, 100, 0, false) == 0, "at Y 100 not yet");
        check(helper, purity(pack, COPY, BuiltinDimensionTypes.OVERWORLD, plains, 150, 1, true) == 2, "a copy of the overworld is an overworld");
        check(helper, purity(pack, Level.NETHER, BuiltinDimensionTypes.NETHER, plains, 150, 0, false) == 0, "the height rule is the overworld's only");

        // biomes by id (a bare name is vanilla's), by tag; a shift is clamped
        check(helper, purity(pack, Level.OVERWORLD, BuiltinDimensionTypes.OVERWORLD, swamp, 62, 1, true) == 0, "a swamp's running water loses its step");
        check(helper, purity(pack, Level.OVERWORLD, BuiltinDimensionTypes.OVERWORLD, mangrove, 62, 0, false) == 0, "a shift below dirty stays dirty");
        check(helper, purity(pack, Level.OVERWORLD, BuiltinDimensionTypes.OVERWORLD, ocean, 30, 2, true) == 0, "sea water is dirty at any depth, by tag");
        check(helper, purity(pack, Level.OVERWORLD, BuiltinDimensionTypes.OVERWORLD, peaks, 150, 0, false) == 1, "a mountain biome above Y 100: its own rule, once");
        check(helper, purity(pack, Level.OVERWORLD, BuiltinDimensionTypes.OVERWORLD, peaks, 150, 3, true) == 3, "a shift above purified stays purified");
        // a rule that names biomes is passed over where the biome is not known
        check(helper, purity(pack, Level.OVERWORLD, BuiltinDimensionTypes.OVERWORLD, null, 62, 1, true) == 1, "biome unknown: biome rules do not fit");
        helper.succeed();
    }

    @GameTest(template = FLOOR, batch = BATCH)
    public static void stillReplacesTheHeightAndKeepsTheRunningStep(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        WaterPurityRules pack = WaterPurityRules.parse(PACK);
        ResourceKey<Level> under = ResourceKey.create(Registries.DIMENSION, new ResourceLocation("undergarden", "undergarden"));
        Holder<Biome> plains = biome(level, Biomes.PLAINS);
        // the mod calls every water below Y 48 cave water (1 still, 2 running); "still": dirty puts it back
        check(helper, purity(pack, under, null, plains, 30, 1, false) == 0, "still water: the rule's purity");
        check(helper, purity(pack, under, null, plains, 30, 2, true) == 1, "running water: the mod's step cleaner");
        WaterPurityRules.Rule r = WaterPurityRules.parse("{\"rules\":[{\"still\":\"acceptable\"}]}").rules().get(0);
        check(helper, r.apply(0, true, 2) == 3 && r.apply(0, true, 0) == 2 && r.apply(3, false, 1) == 2, "the step is the mod's own setting, clamped");
        helper.succeed();
    }

    @GameTest(template = FLOOR, batch = BATCH)
    public static void realWaterIsJudgedAndCauldronsAreNot(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos source = helper.absolutePos(new BlockPos(2, 2, 2)), flow = source.east(), cauldron = helper.absolutePos(new BlockPos(5, 2, 5));
        level.setBlock(source, Blocks.WATER.defaultBlockState(), 3);
        level.setBlock(flow, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 3), 3);
        level.setBlock(cauldron, Blocks.WATER_CAULDRON.defaultBlockState(), 3);
        try {
            String biome = level.getBiome(source).unwrapKey().map(k -> k.location().toString()).orElse("?");
            WaterPurityByPlace.useRulesForTest(WaterPurityRules.parse("{\"rules\":[{\"dimensions\":[\"kind:overworld\"],\"biomes\":[\"" + biome + "\"],\"still\":\"acceptable\"}]}"));
            check(helper, WaterPurityByPlace.active(), "the patch is on with a rule");
            WaterPurityByPlace.Answer answer = WaterPurityByPlace.explain(level, source);
            check(helper, answer.biome() != null && answer.rule() != null, "the biome is read from the loaded chunk and the rule found: " + biome);
            check(helper, WaterPurityByPlace.adjust(level, source, 0) == 2, "a source block: still");
            check(helper, WaterPurityByPlace.adjust(level, flow, 1) == 3, "a flowing block: a step cleaner");
            check(helper, WaterPurityByPlace.adjust(level, cauldron, 1) == 1, "a cauldron keeps what was poured in");
            check(helper, WaterPurityByPlace.adjust(level, source.above(3), 1) == 1, "air keeps the mod's answer");
            // another biome's rule does not reach this water; without rules the mod decides
            WaterPurityByPlace.useRulesForTest(WaterPurityRules.parse("{\"rules\":[{\"biomes\":[\"minecraft:mushroom_fields\"],\"purity\":3}]}"));
            check(helper, WaterPurityByPlace.adjust(level, source, 0) == 0, "a rule for another biome");
            WaterPurityByPlace.useRulesForTest(WaterPurityRules.EMPTY);
            check(helper, !WaterPurityByPlace.active() && WaterPurityByPlace.adjust(level, source, 1) == 1, "no rules: inactive");
        } finally {
            WaterPurityByPlace.useRulesForTest(null);
            level.setBlock(source, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(flow, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(cauldron, Blocks.AIR.defaultBlockState(), 3);
        }
        helper.succeed();
    }

    private static int purity(WaterPurityRules rules, ResourceKey<Level> dimension, ResourceKey<DimensionType> type, Holder<Biome> biome, int y,
                              int modPurity, boolean running) {
        WaterPurityRules.Rule r = rules.first(dimension, type, biome, y);
        return r == null ? modPurity : r.apply(modPurity, running, 1);
    }

    private static Holder<Biome> biome(ServerLevel level, ResourceKey<Biome> key) {
        return level.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(key);
    }

    private static void check(GameTestHelper helper, boolean ok, String what) {
        if (!ok) helper.fail(what);
    }
}
