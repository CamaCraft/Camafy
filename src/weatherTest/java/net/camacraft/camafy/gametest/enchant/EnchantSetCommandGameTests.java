package net.camacraft.camafy.gametest.enchant;

import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.suggestion.Suggestion;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.enchant.command.EnchantSetCommand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.MobType;
import net.camacraft.camafy.enchant.EnchantSanitizer;
import net.camacraft.camafy.enchant.EnchantRules;
import net.camacraft.camafy.enchant.EnchantControl;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;

/**
 * Patch {@code enchant_command} (0.1.152): {@code /enchant} sets a level, replaces a higher or a lower one, takes one
 * off with level 0 (a book's stored one too, a book left with none turned plain), says "had none" for one that isn't
 * there, still refuses a new one the item can't take or another excludes, and suggests 0 to the maximum for the level.
 * Since 0.1.158 it takes any level up to 255, past the maximum (Efficiency 255 mines at once, Sharpness 50 adds its
 * damage), refuses 256, and a {@code max_level} rule that lowers an enchantment still holds the command and what
 * players hold, while the sweep of held items keeps a level past the maximum that no rule lowers.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class EnchantSetCommandGameTests {
    private static final String FLOOR = "weather_floor";

    private static int run(MinecraftServer server, CommandSourceStack source, String command) {
        return server.getCommands().performPrefixedCommand(source, command);
    }

    @GameTest(template = FLOOR, batch = "camafy_enchant_command")
    public static void enchantSetsReplacesAndRemoves(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        if (!EnchantSetCommand.active()) helper.fail("the patch's /enchant should be the server's (patches are on in test runs)");
        Zombie zombie = EntityType.ZOMBIE.create(level);
        if (zombie == null) helper.fail("no zombie");
        zombie.setPos(Vec3.atCenterOf(helper.absolutePos(new BlockPos(2, 2, 2))));
        zombie.setNoAi(true);
        level.addFreshEntity(zombie);
        try {
            CommandSourceStack source = server.createCommandSourceStack().withSuppressedOutput().withLevel(level).withPosition(zombie.position());
            String who = zombie.getStringUUID();
            ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
            EnchantmentHelper.setEnchantments(Map.of(Enchantments.SHARPNESS, 2, Enchantments.UNBREAKING, 3), sword);
            zombie.setItemInHand(InteractionHand.MAIN_HAND, sword);

            // a lower level replaces the higher one; a higher one replaces it back
            if (run(server, source, "enchant " + who + " minecraft:sharpness 1") != 1) helper.fail("sharpness 1 over sharpness 2 should replace it");
            int s = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.SHARPNESS, zombie.getMainHandItem());
            if (s != 1) helper.fail("sharpness should be 1, is " + s);
            if (run(server, source, "enchant " + who + " minecraft:sharpness 5") != 1) helper.fail("sharpness 5 over 1 should replace it");
            if (EnchantmentHelper.getEnchantments(zombie.getMainHandItem()).size() != 2) helper.fail("one sharpness entry, unbreaking kept: " + EnchantmentHelper.getEnchantments(zombie.getMainHandItem()));
            // the same level again changes nothing
            if (run(server, source, "enchant " + who + " minecraft:sharpness 5") != 0) helper.fail("the same level again should change nothing");
            // past the maximum (0.1.158): any level to 255, nothing above it
            if (run(server, source, "enchant " + who + " minecraft:sharpness 6") != 1) helper.fail("sharpness 6, past the maximum, should be set");
            if (run(server, source, "enchant " + who + " minecraft:sharpness 255") != 1) helper.fail("sharpness 255 should be set");
            s = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.SHARPNESS, zombie.getMainHandItem());
            if (s != 255) helper.fail("sharpness should be 255, is " + s);
            if (run(server, source, "enchant " + who + " minecraft:sharpness 256") != 0) helper.fail("256 is more than an item keeps: refused");
            if (EnchantmentHelper.getItemEnchantmentLevel(Enchantments.SHARPNESS, zombie.getMainHandItem()) != 255) helper.fail("a refused 256 changed the level");
            run(server, source, "enchant " + who + " minecraft:sharpness 5");
            // smite is excluded by sharpness: a new one still checks
            if (run(server, source, "enchant " + who + " minecraft:smite 1") != 0) helper.fail("smite beside sharpness should be refused");
            // 0 takes it off, the other stays; 0 again says it had none
            if (run(server, source, "enchant " + who + " minecraft:sharpness 0") != 1) helper.fail("sharpness 0 should take it off");
            Map<?, Integer> left = EnchantmentHelper.getEnchantments(zombie.getMainHandItem());
            if (left.containsKey(Enchantments.SHARPNESS) || !left.containsKey(Enchantments.UNBREAKING)) helper.fail("sharpness gone, unbreaking kept: " + left);
            if (run(server, source, "enchant " + who + " minecraft:sharpness 0") != 0) helper.fail("sharpness 0 again: it had none");
            // now smite fits, as vanilla's /enchant adds it
            if (run(server, source, "enchant " + who + " minecraft:smite 2") != 1) helper.fail("smite on a sword without sharpness should be added");
            // the last one off: no enchantment tag left
            run(server, source, "enchant " + who + " minecraft:smite 0");
            run(server, source, "enchant " + who + " minecraft:unbreaking 0");
            if (zombie.getMainHandItem().isEnchanted()) helper.fail("the sword should have no enchantments left");

            // a book's stored enchantments; the last one off leaves a plain book
            ItemStack book = EnchantedBookItem.createForEnchantment(new EnchantmentInstance(Enchantments.SHARPNESS, 3));
            EnchantedBookItem.addEnchantment(book, new EnchantmentInstance(Enchantments.MENDING, 1));
            zombie.setItemInHand(InteractionHand.MAIN_HAND, book);
            if (run(server, source, "enchant " + who + " minecraft:sharpness 1") != 1) helper.fail("a book's stored sharpness should be set to 1");
            if (EnchantmentHelper.getEnchantments(zombie.getMainHandItem()).getOrDefault(Enchantments.SHARPNESS, 0) != 1) helper.fail("the book's sharpness should be 1: " + EnchantmentHelper.getEnchantments(zombie.getMainHandItem()));
            if (run(server, source, "enchant " + who + " minecraft:sharpness 0") != 1) helper.fail("a book's stored sharpness should come off");
            if (!zombie.getMainHandItem().is(Items.ENCHANTED_BOOK)) helper.fail("with mending left it stays an enchanted book");
            if (run(server, source, "enchant " + who + " minecraft:mending 0") != 1) helper.fail("the book's mending should come off");
            if (!zombie.getMainHandItem().is(Items.BOOK)) helper.fail("a book left with nothing should be a plain book, is " + zombie.getMainHandItem());

            // the level's suggestions: 0 to the maximum
            ParseResults<CommandSourceStack> parse = server.getCommands().getDispatcher().parse("enchant " + who + " minecraft:sharpness ", source);
            List<String> offered = server.getCommands().getDispatcher().getCompletionSuggestions(parse).join().getList().stream().map(Suggestion::getText).toList();
            if (!offered.contains("0") || !offered.contains("5") || offered.contains("6")) helper.fail("the level should suggest 0 to 5: " + offered);
            helper.succeed();
        } finally {
            zombie.discard();
        }
    }

    @GameTest(template = FLOOR, batch = "camafy_enchant_command")
    public static void levelsPastTheMaximumWork(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        Zombie zombie = EntityType.ZOMBIE.create(level);
        if (zombie == null) helper.fail("no zombie");
        zombie.setPos(Vec3.atCenterOf(helper.absolutePos(new BlockPos(2, 2, 2))));
        zombie.setNoAi(true);
        level.addFreshEntity(zombie);
        try {
            CommandSourceStack source = server.createCommandSourceStack().withSuppressedOutput().withLevel(level).withPosition(zombie.position());
            String who = zombie.getStringUUID();
            // Efficiency 255 on a pickaxe: the game adds level * level + 1 to the mining speed
            zombie.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_PICKAXE));
            if (run(server, source, "enchant " + who + " minecraft:efficiency 255") != 1) helper.fail("efficiency 255 should be added to a pickaxe");
            ItemStack pick = zombie.getMainHandItem().copy();
            if (EnchantmentHelper.getItemEnchantmentLevel(Enchantments.BLOCK_EFFICIENCY, pick) != 255) helper.fail("efficiency should be 255: " + EnchantmentHelper.getEnchantments(pick));
            Player miner = helper.makeMockPlayer();
            BlockPos at = helper.absolutePos(new BlockPos(1, 1, 1));
            miner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_PICKAXE));
            float plain = miner.getDigSpeed(Blocks.STONE.defaultBlockState(), at);
            miner.setItemInHand(InteractionHand.MAIN_HAND, pick);
            float fast = miner.getDigSpeed(Blocks.STONE.defaultBlockState(), at);
            // diamond on stone is 8; with Efficiency 255 it is 8 + 65026 (both divided alike when not on the ground)
            if (plain <= 0 || Math.abs(fast / plain - (8f + 255 * 255 + 1) / 8f) > 1f) helper.fail("efficiency 255 mines at " + fast + " against " + plain + " without it");
            // Sharpness 50 on a sword: 0.5 * level + 0.5 more damage
            zombie.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
            if (run(server, source, "enchant " + who + " minecraft:sharpness 50") != 1) helper.fail("sharpness 50 should be added to a sword");
            float bonus = EnchantmentHelper.getDamageBonus(zombie.getMainHandItem(), MobType.UNDEFINED);
            if (Math.abs(bonus - 25.5f) > 0.01f) helper.fail("sharpness 50 adds " + bonus + ", not 25.5");
            // a book takes it too
            zombie.setItemInHand(InteractionHand.MAIN_HAND, EnchantedBookItem.createForEnchantment(new EnchantmentInstance(Enchantments.MENDING, 1)));
            if (run(server, source, "enchant " + who + " minecraft:mending 200") != 1) helper.fail("a book's mending should be set to 200");
            if (EnchantmentHelper.getEnchantments(zombie.getMainHandItem()).getOrDefault(Enchantments.MENDING, 0) != 200) helper.fail("the book's mending should be 200: " + EnchantmentHelper.getEnchantments(zombie.getMainHandItem()));
            helper.succeed();
        } finally {
            zombie.discard();
        }
    }

    @GameTest(template = FLOOR, batch = "camafy_enchant_command_rules")
    public static void aLoweringRuleStillHolds(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        Zombie zombie = EntityType.ZOMBIE.create(level);
        if (zombie == null) helper.fail("no zombie");
        zombie.setPos(Vec3.atCenterOf(helper.absolutePos(new BlockPos(2, 2, 2))));
        zombie.setNoAi(true);
        level.addFreshEntity(zombie);
        try {
            EnchantControl.set(EnchantRules.fromJsonText("{\"existing\": \"remove\", \"rules\": [{\"enchantment\": \"minecraft:knockback\", \"max_level\": 1},"
                    + " {\"enchantment\": \"minecraft:looting\", \"max_level\": 9}]}"), null);
            CommandSourceStack source = server.createCommandSourceStack().withSuppressedOutput().withLevel(level).withPosition(zombie.position());
            String who = zombie.getStringUUID();
            zombie.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
            if (run(server, source, "enchant " + who + " minecraft:knockback 2") != 0) helper.fail("a rule holds knockback at 1: 2 should be refused");
            if (run(server, source, "enchant " + who + " minecraft:knockback 1") != 1) helper.fail("knockback 1 is within the rule");
            // a rule above the enchantment's own maximum lowers nothing: the command goes past it
            if (run(server, source, "enchant " + who + " minecraft:looting 20") != 1) helper.fail("looting 20: the rule (9) is above looting's maximum (3) and lowers nothing");
            if (run(server, source, "enchant " + who + " minecraft:sharpness 50") != 1) helper.fail("sharpness 50 should be set");
            // what players hold: the rule's level, and a level past the maximum that no rule lowers kept
            ItemStack held = new ItemStack(Items.DIAMOND_SWORD);
            EnchantmentHelper.setEnchantments(Map.of(Enchantments.SHARPNESS, 50, Enchantments.KNOCKBACK, 2, Enchantments.MOB_LOOTING, 20), held);
            ItemStack swept = EnchantSanitizer.existing(held);
            Map<?, Integer> after = EnchantmentHelper.getEnchantments(swept);
            if (after.getOrDefault(Enchantments.SHARPNESS, 0) != 50) helper.fail("the sweep should keep sharpness 50: " + after);
            if (after.getOrDefault(Enchantments.MOB_LOOTING, 0) != 20) helper.fail("the sweep should keep looting 20: " + after);
            if (after.getOrDefault(Enchantments.KNOCKBACK, 0) != 1) helper.fail("the sweep should lower knockback to the rule's 1: " + after);
            helper.succeed();
        } finally {
            EnchantControl.set(EnchantRules.EMPTY, null);
            zombie.discard();
        }
    }
}
