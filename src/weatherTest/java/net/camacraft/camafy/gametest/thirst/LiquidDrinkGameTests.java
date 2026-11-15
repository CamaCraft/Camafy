package net.camacraft.camafy.gametest.thirst;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.compat.thirst.LiquidDrink;
import net.camacraft.camafy.compat.thirst.LiquidDrinks;
import net.camacraft.camafy.compat.thirst.Thirst;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Field;

/**
 * Drinking liquids by hand ({@code compat.thirst.LiquidDrinks}) on its server half, without Thirst
 * Was Taken (it isn't on the dev runtime, so {@code handDrinkingWithoutThirst} is switched on for the
 * test): a registered provider's liquid is drunk from within reach, its mouthful's effect applies and
 * a source it uses up is gone; the cooldown, reach, a full hand, the provider's own refusal and the
 * setting off all refuse; water is never anybody's (Thirst Was Taken drinks it). The harness scenario
 * {@code thirst_drink} covers the client click and the real Thirst Was Taken.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class LiquidDrinkGameTests {
    private static final String FLOOR = "weather_floor";

    /** The test's provider answers only while a test runs; providers can't be unregistered. */
    private static volatile boolean active;
    private static volatile boolean useUp;
    private static int drunk;
    private static boolean registered;

    private static void registerOnce() {
        if (registered) return;
        registered = true;
        LiquidDrinks.register(new LiquidDrink() {
            @Override
            public boolean handles(net.minecraft.world.level.material.Fluid fluid) {
                return active && (fluid.isSame(Fluids.LAVA) || fluid.isSame(Fluids.WATER));
            }

            @Override
            public boolean canDrink(ServerLevel level, BlockPos pos, FluidState state, ServerPlayer player) {
                return !level.getBlockState(pos.below()).is(Blocks.GOLD_BLOCK);
            }

            @Override
            public Mouthful drink(ServerLevel level, BlockPos pos, FluidState state, ServerPlayer player) {
                drunk++;
                player.addEffect(new MobEffectInstance(MobEffects.LUCK, 200));
                return new Mouthful(3, 2, useUp);
            }
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_thirst")
    public static void aRegisteredLiquidIsDrunkByHandWithinTheRules(GameTestHelper helper) {
        registerOnce();
        boolean before = config("HAND_DRINKING_WITHOUT_THIRST", true);
        active = true;
        useUp = false;
        try {
            if (Thirst.loaded()) helper.fail("Thirst Was Taken isn't on the dev runtime, yet the bridge says it is");
            if (!LiquidDrinks.enabled()) helper.fail("handDrinkingWithoutThirst on, yet drinking by hand is off");
            if (LiquidDrinks.provider(Fluids.WATER) != null) helper.fail("water has a provider: it must stay Thirst Was Taken's");
            if (LiquidDrinks.provider(Fluids.LAVA) == null) helper.fail("the test provider isn't found for lava");

            BlockPos lava = helper.absolutePos(new BlockPos(1, 1, 1));
            helper.getLevel().setBlock(lava.below(), Blocks.STONE.defaultBlockState(), 3);
            helper.getLevel().setBlock(lava, Fluids.LAVA.defaultFluidState().createLegacyBlock(), 3);

            ServerPlayer player = playerAt(helper, 1, 1, -1);
            int start = drunk;
            if (!LiquidDrinks.drink(player, lava)) helper.fail("a mouthful within reach was refused");
            if (drunk != start + 1) helper.fail("the provider wasn't asked once: " + (drunk - start));
            if (!player.hasEffect(MobEffects.LUCK)) helper.fail("the mouthful's effect didn't apply");
            if (!helper.getLevel().getFluidState(lava).isSource()) helper.fail("a mouthful that doesn't use the block up took it");
            if (LiquidDrinks.drink(player, lava)) helper.fail("a second mouthful in the same tick wasn't held back by the cooldown");

            // a wall between the eyes and the pool: nothing of it is in sight, nothing is drunk (0.1.88)
            ServerPlayer walled = playerAt(helper, 1, 1, -1);
            for (int wy = 2; wy <= 5; wy++) {
                for (int wx = 0; wx <= 2; wx++) helper.getLevel().setBlock(helper.absolutePos(new BlockPos(wx, wy, 0)), Blocks.STONE.defaultBlockState(), 3);
            }
            if (LiquidDrinks.drink(walled, lava)) helper.fail("drank through a wall");
            for (int wy = 2; wy <= 5; wy++) {
                for (int wx = 0; wx <= 2; wx++) helper.getLevel().setBlock(helper.absolutePos(new BlockPos(wx, wy, 0)), Blocks.AIR.defaultBlockState(), 3);
            }

            ServerPlayer far = playerAt(helper, 1, 1, -1);
            far.setPos(far.getX(), far.getY(), far.getZ() - 12);
            if (LiquidDrinks.drink(far, lava)) helper.fail("drank from 12 blocks away");

            ServerPlayer holding = playerAt(helper, 1, 1, -1);
            holding.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
            if (LiquidDrinks.drink(holding, lava)) helper.fail("drank with something in the main hand");

            helper.getLevel().setBlock(lava.below(), Blocks.GOLD_BLOCK.defaultBlockState(), 3);
            if (LiquidDrinks.drink(playerAt(helper, 1, 1, -1), lava)) helper.fail("drank what the provider refused");
            helper.getLevel().setBlock(lava.below(), Blocks.STONE.defaultBlockState(), 3);

            useUp = true;
            if (!LiquidDrinks.drink(playerAt(helper, 1, 1, -1), lava)) helper.fail("the mouthful that uses the block up was refused");
            if (!helper.getLevel().getFluidState(lava).isEmpty() && helper.getLevel().getFluidState(lava).isSource()) {
                helper.fail("a mouthful that uses the block up left the source: " + helper.getLevel().getBlockState(lava));
            }

            helper.getLevel().setBlock(lava, Fluids.WATER.defaultFluidState().createLegacyBlock(), 3);
            if (LiquidDrinks.drink(playerAt(helper, 1, 1, -1), lava)) helper.fail("drank water: Thirst Was Taken's own");

            config("HAND_DRINKING_WITHOUT_THIRST", false);
            helper.getLevel().setBlock(lava, Fluids.LAVA.defaultFluidState().createLegacyBlock(), 3);
            if (LiquidDrinks.enabled()) helper.fail("without Thirst Was Taken and with handDrinkingWithoutThirst off, it is still on");
            if (LiquidDrinks.drink(playerAt(helper, 1, 1, -1), lava)) helper.fail("drank with drinking by hand off");
        } finally {
            active = false;
            useUp = false;
            config("HAND_DRINKING_WITHOUT_THIRST", before);
            helper.getLevel().setBlock(helper.absolutePos(new BlockPos(1, 1, 1)), Blocks.AIR.defaultBlockState(), 3);
        }
        helper.succeed();
    }

    /** 0.1.42's {@code handDrinkingFollowsThirst} only matters with the mod installed: without it nothing changes. */
    @GameTest(template = FLOOR, batch = "camafy_thirst_bridge")
    public static void followingThirstsOwnSettingChangesNothingWithoutTheMod(GameTestHelper helper) {
        boolean without = config("HAND_DRINKING_WITHOUT_THIRST", true);
        boolean follows = config("HAND_DRINKING_FOLLOWS_THIRST", true);
        try {
            if (Thirst.loaded()) helper.fail("Thirst Was Taken isn't on the dev runtime, yet the bridge says it is");
            if (Thirst.canDrinkByHand()) helper.fail("Thirst Was Taken's canDrinkByHand read true without the mod");
            if (!LiquidDrinks.enabled()) helper.fail("without the mod, handDrinkingWithoutThirst on: drinking by hand must be on");
            config("HAND_DRINKING_FOLLOWS_THIRST", false);
            if (!LiquidDrinks.enabled()) helper.fail("handDrinkingFollowsThirst off changed the answer without the mod");
            config("HAND_DRINKING_WITHOUT_THIRST", false);
            if (LiquidDrinks.enabled()) helper.fail("without the mod and handDrinkingWithoutThirst off, drinking by hand must be off");
        } finally {
            config("HAND_DRINKING_WITHOUT_THIRST", without);
            config("HAND_DRINKING_FOLLOWS_THIRST", follows);
        }
        helper.succeed();
    }

    @GameTest(template = FLOOR, batch = "camafy_thirst_bridge")
    public static void withoutThirstWasTakenTheBridgeIsHarmless(GameTestHelper helper) {
        ServerPlayer player = playerAt(helper, 1, 1, -1);
        if (Thirst.loaded()) helper.fail("the bridge says Thirst Was Taken is loaded on the dev runtime");
        if (Thirst.thirst(player).isPresent() || Thirst.quenched(player).isPresent()) helper.fail("thirst read without the mod");
        Thirst.drink(player, 5, 5); // must do nothing, and not throw
        if (Thirst.bothHandsNeeded() || Thirst.waterByHand()) helper.fail("Thirst Was Taken's settings read without the mod");
        helper.succeed();
    }

    private static ServerPlayer playerAt(GameTestHelper helper, int x, int y, int z) {
        // a fake player (a fresh one each time, so each has its own cooldown): the mock server player's
        // connection has no channel, which Forge's networking trips over
        ServerPlayer player = net.minecraftforge.common.util.FakePlayerFactory.get(helper.getLevel(),
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "drinker"));
        BlockPos at = helper.absolutePos(new BlockPos(x, y, z));
        player.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        return player;
    }

    /** Sets one of CamafyConfig's private boolean values for the test; returns what it was. */
    private static boolean config(String field, boolean value) {
        try {
            Field f = CamafyConfig.class.getDeclaredField(field);
            f.setAccessible(true);
            @SuppressWarnings("unchecked")
            ForgeConfigSpec.ConfigValue<Boolean> v = (ForgeConfigSpec.ConfigValue<Boolean>) f.get(null);
            boolean was = v.get();
            v.set(value);
            return was;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
