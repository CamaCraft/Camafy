package net.camacraft.camafy.gametest.enchant;

import com.mojang.authlib.GameProfile;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.enchant.EnchantControl;
import net.camacraft.camafy.enchant.EnchantRules;
import net.camacraft.camafy.enchant.EnchantSanitizer;
import net.camacraft.camafy.enchant.EnchantSource;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerData;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerType;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Camafy 0.1.109's enchantment control, on vanilla's enchantments: a rule file's grammar and what it resolves to, the
 * table's and loot's random picks (a disabled one and one shut out of the table never offered, a cap, a weight), an
 * exclusive pair never picked together and refused at the anvil, a cap and a disabled book at the anvil with a control
 * that still combines, loot's and trades' stacks, an inventory swept, {@code /enchant} refused above a cap, and a book
 * left out of JEI. Every test puts its rules in force without the file and puts the empty set back after.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class EnchantControlGameTests {
    private static final String FLOOR = "weather_floor";

    /** knockback disabled, sharpness capped at 3, smite not from the table, fire aspect and looting exclusive, unbreaking weighted. */
    private static final String RULES = """
            {
              "existing": "remove",
              "rules": [
                {"enchantment": "minecraft:knockback", "disabled": true, "reason": "test"},
                {"enchantment": "minecraft:sharpness", "max_level": 3},
                {"enchantment": "minecraft:smite", "table": false},
                {"enchantment": "minecraft:unbreaking", "weight": 50}
              ],
              "exclusive": [
                {"name": "test pair", "enchantments": ["minecraft:fire_aspect", "minecraft:looting"]}
              ]
            }
            """;

    private static void force(String json) {
        EnchantControl.set(EnchantRules.fromJsonText(json), null);
    }

    private static void clear() {
        EnchantControl.set(EnchantRules.EMPTY, null);
    }

    private static FakePlayer fake(ServerLevel level, String name, Vec3 at) {
        FakePlayer p = FakePlayerFactory.get(level, new GameProfile(
                UUID.nameUUIDFromBytes(("camafy-enchant-" + name).getBytes(StandardCharsets.UTF_8)), "ench_" + name));
        p.setPos(at.x, at.y, at.z);
        p.getInventory().clearContent();
        return p;
    }

    private static ItemStack book(Enchantment e, int level) {
        return EnchantedBookItem.createForEnchantment(new EnchantmentInstance(e, level));
    }

    private static ItemStack sword(Map<Enchantment, Integer> enchantments) {
        ItemStack s = new ItemStack(Items.DIAMOND_SWORD);
        EnchantmentHelper.setEnchantments(enchantments, s);
        return s;
    }

    @GameTest(template = FLOOR, batch = "camafy_enchant")
    public static void theRulesResolveAsWritten(GameTestHelper helper) {
        try {
            force(RULES);
            if (!EnchantControl.active()) helper.fail("the rules are not in force");
            if (!EnchantControl.disabled(Enchantments.KNOCKBACK)) helper.fail("knockback isn't disabled");
            if (EnchantControl.cap(Enchantments.SHARPNESS) != 3) helper.fail("sharpness's cap is " + EnchantControl.cap(Enchantments.SHARPNESS));
            if (EnchantControl.cap(Enchantments.UNBREAKING) != 3) helper.fail("unbreaking's cap moved: " + EnchantControl.cap(Enchantments.UNBREAKING));
            if (EnchantControl.allowed(Enchantments.SMITE, EnchantSource.TABLE)) helper.fail("smite is allowed at the table");
            if (!EnchantControl.allowed(Enchantments.SMITE, EnchantSource.LOOT)) helper.fail("smite isn't allowed in loot");
            if (!EnchantControl.exclusive(Enchantments.FIRE_ASPECT, Enchantments.MOB_LOOTING)) helper.fail("the pair isn't exclusive");
            if (Enchantments.FIRE_ASPECT.isCompatibleWith(Enchantments.MOB_LOOTING)) helper.fail("isCompatibleWith still says yes for the pair");
            if (!Enchantments.FIRE_ASPECT.isCompatibleWith(Enchantments.SHARPNESS)) helper.fail("fire aspect and sharpness are no longer compatible");
            if (EnchantControl.weight(Enchantments.UNBREAKING) != 50) helper.fail("unbreaking's weight is " + EnchantControl.weight(Enchantments.UNBREAKING));
            // a whole-mod pattern and a later rule winning
            force("{\"rules\": [{\"enchantment\": \"minecraft:*\", \"trades\": false}, {\"enchantment\": \"minecraft:unbreaking\", \"trades\": true}]}");
            if (EnchantControl.allowed(Enchantments.MENDING, EnchantSource.TRADES)) helper.fail("the pattern didn't shut mending out of trades");
            if (!EnchantControl.allowed(Enchantments.UNBREAKING, EnchantSource.TRADES)) helper.fail("the later rule didn't let unbreaking back");
            try {
                EnchantRules.fromJsonText("{\"rules\": [{\"enchantment\": \"minecraft:sharpness\", \"max_level\": 0}]}");
                helper.fail("a max_level of 0 was accepted");
            } catch (IllegalArgumentException expected) {
                // as it should be
            }
            clear();
            if (EnchantControl.active() || !Enchantments.FIRE_ASPECT.isCompatibleWith(Enchantments.MOB_LOOTING)) helper.fail("the empty rules left something in force");
            helper.succeed();
        } finally {
            clear();
        }
    }

    @GameTest(template = FLOOR, batch = "camafy_enchant")
    public static void theTableAndLootPickByTheRules(GameTestHelper helper) {
        try {
            force(RULES);
            ItemStack target = new ItemStack(Items.DIAMOND_SWORD);
            List<EnchantmentInstance> table = EnchantControl.withSource(EnchantSource.TABLE, () -> EnchantmentHelper.getAvailableEnchantmentResults(30, target, false));
            List<EnchantmentInstance> loot = EnchantControl.withSource(EnchantSource.LOOT, () -> EnchantmentHelper.getAvailableEnchantmentResults(30, target, false));
            Set<Enchantment> inTable = new HashSet<>();
            for (EnchantmentInstance i : table) {
                inTable.add(i.enchantment);
                if (i.enchantment == Enchantments.SHARPNESS && i.level > 3) helper.fail("the table offers sharpness " + i.level);
                if (i.enchantment == Enchantments.UNBREAKING && i.getWeight().asInt() != 50) helper.fail("unbreaking's weight in the pick is " + i.getWeight().asInt());
            }
            if (inTable.contains(Enchantments.KNOCKBACK)) helper.fail("the table offers knockback");
            if (inTable.contains(Enchantments.SMITE)) helper.fail("the table offers smite");
            if (!inTable.contains(Enchantments.SHARPNESS)) helper.fail("the table offers no sharpness at all");
            if (loot.stream().noneMatch(i -> i.enchantment == Enchantments.SMITE)) helper.fail("loot offers no smite");
            if (loot.stream().anyMatch(i -> i.enchantment == Enchantments.KNOCKBACK)) helper.fail("loot offers knockback");
            // the exclusive pair never together in a full pick
            RandomSource random = RandomSource.create(4L);
            for (int n = 0; n < 400; n++) {
                List<EnchantmentInstance> pick = EnchantControl.withSource(EnchantSource.TABLE, () -> EnchantmentHelper.selectEnchantment(random, new ItemStack(Items.DIAMOND_SWORD), 30, false));
                boolean fire = pick.stream().anyMatch(i -> i.enchantment == Enchantments.FIRE_ASPECT);
                boolean looting = pick.stream().anyMatch(i -> i.enchantment == Enchantments.MOB_LOOTING);
                if (fire && looting) helper.fail("pick " + n + " has fire aspect and looting together");
                if (pick.stream().anyMatch(i -> i.enchantment == Enchantments.KNOCKBACK)) helper.fail("pick " + n + " has knockback");
            }
            helper.succeed();
        } finally {
            clear();
        }
    }

    @GameTest(template = FLOOR, batch = "camafy_enchant")
    public static void theAnvilHoldsTheRulesAndStillCombines(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FakePlayer p = fake(level, "anvil", Vec3.atCenterOf(helper.absolutePos(new BlockPos(2, 3, 2))));
        try {
            force(RULES);
            AnvilMenu anvil = new AnvilMenu(0, p.getInventory(), ContainerLevelAccess.create(level, helper.absolutePos(new BlockPos(1, 2, 1))));
            // control: unbreaking onto a sword still works
            anvil.getSlot(0).set(sword(Map.of(Enchantments.SHARPNESS, 2)));
            anvil.getSlot(1).set(book(Enchantments.UNBREAKING, 2));
            ItemStack result = anvil.getSlot(2).getItem();
            if (EnchantmentHelper.getItemEnchantmentLevel(Enchantments.UNBREAKING, result) != 2) helper.fail("the control combine gave " + EnchantmentHelper.getEnchantments(result));
            // the exclusive pair: looting is not added to a fire aspect sword
            anvil.getSlot(0).set(sword(Map.of(Enchantments.FIRE_ASPECT, 2)));
            anvil.getSlot(1).set(book(Enchantments.MOB_LOOTING, 3));
            result = anvil.getSlot(2).getItem();
            if (EnchantmentHelper.getItemEnchantmentLevel(Enchantments.MOB_LOOTING, result) > 0) helper.fail("looting joined fire aspect: " + EnchantmentHelper.getEnchantments(result));
            // the cap: sharpness III and III would be IV; it stays III, so the anvil makes nothing
            anvil.getSlot(0).set(sword(Map.of(Enchantments.SHARPNESS, 3)));
            anvil.getSlot(1).set(book(Enchantments.SHARPNESS, 3));
            result = anvil.getSlot(2).getItem();
            if (EnchantmentHelper.getItemEnchantmentLevel(Enchantments.SHARPNESS, result) > 3) helper.fail("sharpness went past its cap: " + EnchantmentHelper.getEnchantments(result));
            if (!result.isEmpty()) helper.fail("a combine that adds nothing left a result: " + result + " " + EnchantmentHelper.getEnchantments(result));
            // disabled: a knockback book adds nothing
            anvil.getSlot(0).set(sword(Map.of(Enchantments.SHARPNESS, 1)));
            anvil.getSlot(1).set(book(Enchantments.KNOCKBACK, 2));
            result = anvil.getSlot(2).getItem();
            if (EnchantmentHelper.getItemEnchantmentLevel(Enchantments.KNOCKBACK, result) > 0) helper.fail("knockback was added: " + EnchantmentHelper.getEnchantments(result));
            helper.succeed();
        } finally {
            clear();
        }
    }

    @GameTest(template = FLOOR, batch = "camafy_enchant")
    public static void lootAndTradesAndHeldItemsFollowTheRules(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        FakePlayer p = fake(level, "held", Vec3.atCenterOf(helper.absolutePos(new BlockPos(2, 3, 2))));
        try {
            force(RULES);
            RandomSource random = RandomSource.create(9L);
            // loot: a knockback book gets another enchantment (never knockback) or becomes a book; sharpness V drops to III
            ItemStack fixedBook = EnchantSanitizer.forSource(book(Enchantments.KNOCKBACK, 1), EnchantSource.LOOT, random);
            if (EnchantmentHelper.getItemEnchantmentLevel(Enchantments.KNOCKBACK, fixedBook) > 0
                    || EnchantmentHelper.getEnchantments(fixedBook).containsKey(Enchantments.KNOCKBACK)) helper.fail("loot kept the knockback book");
            ItemStack fixedSword = EnchantSanitizer.forSource(sword(Map.of(Enchantments.SHARPNESS, 5)), EnchantSource.LOOT, random);
            if (EnchantmentHelper.getItemEnchantmentLevel(Enchantments.SHARPNESS, fixedSword) != 3) helper.fail("loot's sharpness V became " + EnchantmentHelper.getEnchantments(fixedSword));
            // held items: the knockback book becomes a book, the sword is lowered
            p.getInventory().setItem(0, book(Enchantments.KNOCKBACK, 2));
            p.getInventory().setItem(1, sword(Map.of(Enchantments.SHARPNESS, 5, Enchantments.UNBREAKING, 3)));
            int changed = EnchantControl.sweep(p, false);
            if (changed != 2) helper.fail("the sweep changed " + changed + " items, not 2");
            if (!p.getInventory().getItem(0).is(Items.BOOK)) helper.fail("the knockback book is " + p.getInventory().getItem(0));
            ItemStack held = p.getInventory().getItem(1);
            if (EnchantmentHelper.getItemEnchantmentLevel(Enchantments.SHARPNESS, held) != 3 || EnchantmentHelper.getItemEnchantmentLevel(Enchantments.UNBREAKING, held) != 3) {
                helper.fail("the held sword is " + EnchantmentHelper.getEnchantments(held));
            }
            // JEI and the creative tabs: a knockback book and a sharpness V book are left out, unbreaking II isn't
            if (!EnchantControl.hidesStack(book(Enchantments.KNOCKBACK, 1))) helper.fail("the knockback book isn't hidden");
            if (!EnchantControl.hidesStack(book(Enchantments.SHARPNESS, 5))) helper.fail("the sharpness V book isn't hidden");
            if (EnchantControl.hidesStack(book(Enchantments.UNBREAKING, 2))) helper.fail("the unbreaking book is hidden");
            // trades: five common enchantments shut out of trades never come from a librarian, the others still do
            force("{\"rules\": [{\"enchantment\": \"minecraft:mending\", \"trades\": false}, {\"enchantment\": \"minecraft:unbreaking\", \"trades\": false},"
                    + " {\"enchantment\": \"minecraft:sharpness\", \"trades\": false}, {\"enchantment\": \"minecraft:efficiency\", \"trades\": false},"
                    + " {\"enchantment\": \"minecraft:protection\", \"trades\": false}]}");
            Set<Enchantment> shut = Set.of(Enchantments.MENDING, Enchantments.UNBREAKING, Enchantments.SHARPNESS, Enchantments.BLOCK_EFFICIENCY, Enchantments.ALL_DAMAGE_PROTECTION);
            int books = 0;
            for (int n = 0; n < 80; n++) {
                Villager v = EntityType.VILLAGER.create(level);
                if (v == null) continue;
                v.setPos(Vec3.atCenterOf(helper.absolutePos(new BlockPos(1, 2, 1))));
                v.setVillagerData(new VillagerData(VillagerType.PLAINS, VillagerProfession.LIBRARIAN, 1));
                if (v.getOffers().isEmpty()) helper.fail("a librarian was left with no offer at all");
                for (MerchantOffer offer : v.getOffers()) {
                    ItemStack r = offer.getResult();
                    if (!r.is(Items.ENCHANTED_BOOK)) continue;
                    books++;
                    for (Enchantment e : EnchantmentHelper.getEnchantments(r).keySet()) {
                        if (shut.contains(e)) helper.fail("a librarian offers " + e.getDescriptionId() + ", which is shut out of trades");
                    }
                }
                v.discard();
            }
            if (books == 0) helper.fail("80 librarians offered no book at all");
            // /enchant above a cap fails, at the cap works
            force(RULES);
            var zombie = EntityType.ZOMBIE.create(level);
            if (zombie == null) helper.fail("no zombie");
            zombie.setPos(Vec3.atCenterOf(helper.absolutePos(new BlockPos(2, 2, 2))));
            zombie.setNoAi(true);
            zombie.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
            level.addFreshEntity(zombie);
            var source = server.createCommandSourceStack().withSuppressedOutput().withLevel(level).withPosition(zombie.position());
            String who = zombie.getStringUUID();
            int high = server.getCommands().performPrefixedCommand(source, "enchant " + who + " minecraft:sharpness 4");
            int ok = server.getCommands().performPrefixedCommand(source, "enchant " + who + " minecraft:sharpness 3");
            int off = server.getCommands().performPrefixedCommand(source, "enchant " + who + " minecraft:knockback 1");
            zombie.discard();
            if (high > 0) helper.fail("/enchant sharpness 4 went through above the cap");
            if (ok <= 0) helper.fail("/enchant sharpness 3 failed");
            if (off > 0) helper.fail("/enchant knockback went through though it is disabled");
            helper.succeed();
        } finally {
            clear();
        }
    }
}
