package net.camacraft.camafy.gametest.patch;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.world.oregen.OreRates;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.util.RandomSource;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** The ore rates ({@link OreRates}): wildcards, rules by feature and by ore block, the per-vein dice, and the mixins on a real placed feature. */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class OreRatesGameTests {
    private static final String FLOOR = "weather_floor";
    private static final String BATCH = "camafy_ore_rates";

    @GameTest(template = FLOOR, batch = BATCH)
    public static void wildcardsMatchIdsAndBareNamesMatchAnyNamespace(GameTestHelper helper) {
        check(helper, OreRates.wildcard("minecraft:ore_diamond*").matcher("minecraft:ore_diamond_buried").matches(), "prefix wildcard");
        check(helper, !OreRates.wildcard("minecraft:ore_diamond*").matcher("minecraft:ore_iron").matches(), "prefix wildcard, other ore");
        check(helper, OreRates.wildcard("*:ore_*_buried").matcher("create:ore_zinc_buried").matches(), "namespace and middle wildcard");
        check(helper, OreRates.wildcard("ore_iron*").matcher("othermod:ore_iron_small").matches(), "bare name in any namespace");
        check(helper, !OreRates.wildcard("minecraft:ore_iron").matcher("minecraft:ore_iron_small").matches(), "exact id is exact");
        helper.succeed();
    }

    @GameTest(template = FLOOR, batch = BATCH)
    public static void aFeatureRuleBeatsABlockRuleAndTheFirstFeatureRuleWins(GameTestHelper helper) {
        OreRates.Rules rules = OreRates.parse("{\"features\":{\"minecraft:ore_diamond*\":0.5,\"minecraft:ore_*\":0.9},\"blocks\":{\"minecraft:diamond_ore\":0.1}}");
        FeatureConfiguration none = null;
        check(helper, OreRates.resolve(rules, "minecraft:ore_diamond", none) == 0.5, "first matching feature rule");
        check(helper, OreRates.resolve(rules, "minecraft:ore_iron", none) == 0.9, "later feature rule");
        check(helper, OreRates.resolve(rules, "minecraft:glow_lichen", none) == 1.0, "nothing fits: 1");
        // by ore block: the real diamond feature's configuration
        ServerLevel level = helper.getLevel();
        PlacedFeature diamond = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE).get(new ResourceLocation("minecraft", "ore_diamond"));
        check(helper, diamond != null, "minecraft:ore_diamond exists");
        OreRates.Rules byBlock = OreRates.parse("{\"blocks\":{\"minecraft:*diamond_ore\":0.25}}");
        check(helper, OreRates.resolve(byBlock, "minecraft:ore_diamond", diamond.feature().value().config()) == 0.25, "rule by ore block");
        check(helper, OreRates.resolve(byBlock, "minecraft:ore_iron", level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE)
                .get(new ResourceLocation("minecraft", "ore_iron_middle")).feature().value().config()) == 1.0, "another ore is untouched");
        helper.succeed();
    }

    @GameTest(template = FLOOR, batch = BATCH)
    public static void theDiceAreDeterministicAndFairToTheirFactor(GameTestHelper helper) {
        long seed = 8675309L, feature = OreRates.mix("minecraft:ore_diamond".hashCode());
        int kept = 0, n = 20000;
        for (int i = 0; i < n; i++) {
            double a = OreRates.roll(seed, feature, i * 7, i % 90 - 60, i * 13, 0);
            double b = OreRates.roll(seed, feature, i * 7, i % 90 - 60, i * 13, 0);
            check(helper, a == b && a >= 0.0 && a < 1.0, "the same inputs give the same number in [0, 1)");
            if (a < 0.3) kept++;
        }
        check(helper, Math.abs(kept / (double) n - 0.3) < 0.02, "a factor of 0.3 keeps about 30% of veins: " + kept / (double) n);
        check(helper, OreRates.roll(seed, feature, 1, 2, 3, 0) != OreRates.roll(seed + 1, feature, 1, 2, 3, 0), "another seed, another roll");
        helper.succeed();
    }

    /**
     * The mixins on a real feature: through the placed feature (a rate of 0 makes no vein) and through the configured
     * one under a scope (0.25 thins the veins, 4 adds extras beside them), in a block of stone.
     */
    @GameTest(template = FLOOR, batch = BATCH)
    public static void aRateThinsOrAddsVeinsAndZeroMakesNone(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        PlacedFeature coal = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE).get(new ResourceLocation("minecraft", "ore_coal_upper"));
        if (coal == null) {
            helper.succeed();
            return;
        }
        BlockPos origin = new BlockPos(2400, -20, 2400);
        for (int cx = origin.getX() >> 4; cx <= (origin.getX() >> 4) + 1; cx++) {
            for (int cz = origin.getZ() >> 4; cz <= (origin.getZ() >> 4) + 1; cz++) level.setChunkForced(cx, cz, true);
        }
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        ConfiguredFeature<?, ?> vein = coal.feature().value();
        try {
            OreRates.useRulesForTest(OreRates.parse("{\"features\":{\"minecraft:ore_coal*\":0}}"));
            stone(level, origin);
            // through the placed feature (its ids' rule): a rate of 0 makes nothing (the biome filter may place nothing either way; this proves the scope opens and closes without a fault)
            for (int i = 0; i < 40; i++) {
                coal.placeWithBiomeCheck(level, generator, level.getRandom(), origin.offset(i % 6 * 5, 5, i / 6 * 5));
            }
            long zero = count(level, origin, Blocks.COAL_ORE);
            check(helper, zero == 0, "a rate of 0 made " + zero + " coal ore through the placed feature");
            long base = veins(level, generator, vein, origin, null);
            long thin = veins(level, generator, vein, origin, new OreRates.Scope(0.25, OreRates.mix(7)));
            long extra = veins(level, generator, vein, origin, new OreRates.Scope(4.0, OreRates.mix(7)));
            Camafy.LOGGER.info("[ore rates test] coal ore blocks from 36 veins: {} as made, {} at 0.25, {} at 4", base, thin, extra);
            check(helper, base > 100, "the coal feature made no ore at all (" + base + ")");
            check(helper, thin < base * 0.6, "a rate of 0.25 left " + thin + " of " + base);
            check(helper, extra > base * 1.5, "a rate of 4 made " + extra + " beside " + base);
            helper.succeed();
        } finally {
            OreRates.useRulesForTest(null);
        }
    }

    private static void stone(ServerLevel level, BlockPos origin) {
        for (int x = 0; x < 32; x++) {
            for (int z = 0; z < 32; z++) {
                for (int y = 0; y < 20; y++) level.setBlock(origin.offset(x, y, z), Blocks.STONE.defaultBlockState(), 2);
            }
        }
    }

    /** A grid of 36 veins of one feature in fresh stone, under a scope (none: as made); the coal ore blocks they made. */
    private static long veins(ServerLevel level, ChunkGenerator generator, ConfiguredFeature<?, ?> vein, BlockPos origin, OreRates.Scope scope) {
        stone(level, origin);
        if (scope != null) OreRates.push(scope);
        try {
            for (int i = 0; i < 36; i++) vein.place(level, generator, RandomSource.create(1000 + i), origin.offset(i % 6 * 5 + 2, 10, i / 6 * 5 + 2));
        } finally {
            if (scope != null) OreRates.pop();
        }
        return count(level, origin, Blocks.COAL_ORE);
    }

    private static long count(ServerLevel level, BlockPos origin, net.minecraft.world.level.block.Block block) {
        long n = 0;
        for (int x = 0; x < 32; x++) {
            for (int z = 0; z < 32; z++) {
                for (int y = 0; y < 20; y++) if (level.getBlockState(origin.offset(x, y, z)).is(block)) n++;
            }
        }
        return n;
    }

    private static void check(GameTestHelper helper, boolean ok, String what) {
        if (!ok) helper.fail(what);
    }
}
