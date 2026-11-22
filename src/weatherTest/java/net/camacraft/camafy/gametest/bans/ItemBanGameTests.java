package net.camacraft.camafy.gametest.bans;

import com.mojang.authlib.GameProfile;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.bans.BanEnforcement;
import net.camacraft.camafy.bans.BanBypass;
import net.camacraft.camafy.bans.BanEntry;
import net.camacraft.camafy.bans.BanFile;
import net.camacraft.camafy.bans.BanKind;
import net.camacraft.camafy.bans.BanList;
import net.camacraft.camafy.bans.BanMenu;
import net.camacraft.camafy.bans.ItemBans;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.network.protocol.game.ClientboundUpdateRecipesPacket;
import net.camacraft.camafy.bans.BanRecipes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Camafy 0.1.70's item bans on the server: recipes hidden from every lookup (and the set itself left alone) and back, a fake player's inventory, ender chest and shulker
 * box swept, a dropped banned item never existing and one on the ground vanishing when the ban is made, a pickup
 * refused, a banned block not placed, an NBT ban hitting only the matching potion, a tag ban and a wildcard with an
 * exception, the file round trip and the kinds' grammar. Every test puts the list in force without writing the file
 * ({@code ItemBans.apply(server, list, false)}) and empties it after.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class ItemBanGameTests {
    private static final String FLOOR = "weather_floor";
    private static final ResourceLocation TNT_RECIPE = new ResourceLocation("minecraft", "tnt");

    private static FakePlayer fake(ServerLevel level, String name, Vec3 at) {
        FakePlayer p = FakePlayerFactory.get(level, new GameProfile(
                UUID.nameUUIDFromBytes(("camafy-bans-" + name).getBytes(StandardCharsets.UTF_8)), "bans_" + name));
        p.setPos(at.x, at.y, at.z);
        p.getInventory().clearContent();
        p.getEnderChestInventory().clearContent();
        return p;
    }

    private static BanEntry entry(String item, Set<BanKind> kinds) {
        return new BanEntry(item, kinds, null, List.of(), "a test", "gametest", "2026-11-02T00:00:00Z");
    }

    private static void force(MinecraftServer server, BanEntry... entries) {
        ItemBans.applyNow(server, new BanList(List.of(entries), false, false), false);
    }

    private static void clear(MinecraftServer server) {
        ItemBans.applyNow(server, BanList.EMPTY, false);
    }

    /** A 3x3 crafting grid holding vanilla's tnt recipe (gunpowder and sand). */
    private static TransientCraftingContainer tntGrid(FakePlayer player) {
        TransientCraftingContainer grid = new TransientCraftingContainer(new CraftingMenu(0, player.getInventory()), 3, 3);
        for (int i = 0; i < 9; i++) grid.setItem(i, new ItemStack(i % 2 == 0 ? Items.GUNPOWDER : Items.SAND));
        return grid;
    }

    private static boolean makesTnt(Recipe<?> recipe, MinecraftServer server) {
        try {
            return recipe.getResultItem(server.registryAccess()).is(Items.TNT);
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ---- recipes ----------------------------------------------------------------------------------------------------

    @GameTest(template = FLOOR, batch = "camafy_bans_recipes")
    public static void aRecipeBanHidesTheRecipesFromEveryLookupAndLeavesTheSetAlone(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        RecipeManager recipes = server.getRecipeManager();
        FakePlayer p = fake(level, "craft", Vec3.atCenterOf(helper.absolutePos(new BlockPos(2, 3, 2))));
        try {
            if (recipes.byKey(TNT_RECIPE).isEmpty()) helper.fail("vanilla's tnt recipe isn't loaded");
            long ids = recipes.getRecipeIds().count();
            int all = recipes.getRecipes().size();
            int raw = BanRecipes.rawRecipes(recipes).size();
            if (raw != all) helper.fail("with no ban the raw set and getRecipes differ: " + raw + " / " + all);
            TransientCraftingContainer grid = tntGrid(p);
            if (recipes.getRecipeFor(RecipeType.CRAFTING, grid, level).isEmpty()) helper.fail("the tnt grid finds no recipe with no ban");

            ItemBans.Outcome outcome = ItemBans.apply(server, new BanList(List.of(entry("minecraft:tnt", EnumSet.of(BanKind.RECIPE))), false, false), false);
            if (outcome.recipesRemoved() < 1) helper.fail("no recipe counted as removed: " + outcome);
            if (recipes.byKey(TNT_RECIPE).isPresent()) helper.fail("byKey still finds tnt's recipe");
            if (recipes.getRecipeFor(RecipeType.CRAFTING, grid, level).isPresent()) helper.fail("the tnt grid still crafts");
            if (recipes.getRecipesFor(RecipeType.CRAFTING, grid, level).stream().anyMatch(r -> makesTnt(r, server))) helper.fail("getRecipesFor still lists tnt");
            if (recipes.getAllRecipesFor(RecipeType.CRAFTING).stream().anyMatch(r -> makesTnt(r, server))) helper.fail("getAllRecipesFor still lists a tnt recipe");
            if (recipes.getRecipes().stream().anyMatch(r -> makesTnt(r, server))) helper.fail("getRecipes still lists a tnt recipe");
            if (recipes.getRecipes().size() != all - outcome.recipesRemoved()) helper.fail("getRecipes: " + recipes.getRecipes().size() + " of " + all + " with " + outcome.recipesRemoved() + " banned");
            // the set itself and what a client is sent are untouched
            if (recipes.getRecipeIds().count() != ids) helper.fail("the recipe ids changed: " + recipes.getRecipeIds().count() + " of " + ids);
            if (BanRecipes.rawRecipes(recipes).size() != raw) helper.fail("the raw set changed: " + BanRecipes.rawRecipes(recipes).size() + " of " + raw);
            ClientboundUpdateRecipesPacket packet = new ClientboundUpdateRecipesPacket(recipes.getRecipes());
            if (packet.getRecipes().size() != raw) helper.fail("the sync packet carries " + packet.getRecipes().size() + " recipes, not the whole " + raw);
            if (packet.getRecipes().stream().noneMatch(r -> makesTnt(r, server))) helper.fail("the sync packet lacks the tnt recipe");
            // another kind leaves the lookups alone
            force(server, entry("minecraft:tnt", EnumSet.of(BanKind.INVENTORY)));
            if (recipes.byKey(TNT_RECIPE).isEmpty()) helper.fail("an inventory-only ban hid the recipe");
            if (recipes.getRecipeFor(RecipeType.CRAFTING, grid, level).isEmpty()) helper.fail("an inventory-only ban stopped the craft");
            clear(server);
            if (recipes.byKey(TNT_RECIPE).isEmpty()) helper.fail("tnt's recipe didn't come back");
            if (recipes.getRecipeFor(RecipeType.CRAFTING, grid, level).isEmpty()) helper.fail("the tnt grid doesn't craft after the unban");
            if (recipes.getRecipes().size() != all) helper.fail("getRecipes after the unban: " + recipes.getRecipes().size() + " of " + all);
        } finally {
            clear(server);
        }
        helper.succeed();
    }

    // ---- inventories ------------------------------------------------------------------------------------------------

    @GameTest(template = FLOOR, batch = "camafy_bans_inventory")
    public static void aBannedStackLeavesAPlayersInventoryEnderChestAndShulkerBox(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        FakePlayer p = fake(level, "inv", Vec3.atCenterOf(helper.absolutePos(new BlockPos(2, 3, 2))));
        try {
            p.getInventory().setItem(0, new ItemStack(Items.TNT, 5));
            p.getInventory().setItem(1, new ItemStack(Items.STONE, 3));
            p.getEnderChestInventory().setItem(0, new ItemStack(Items.TNT, 1));
            ItemStack box = new ItemStack(Items.SHULKER_BOX);
            ListTag items = new ListTag();
            CompoundTag tnt = new ItemStack(Items.TNT, 3).save(new CompoundTag());
            tnt.putByte("Slot", (byte) 0);
            CompoundTag stone = new ItemStack(Items.STONE, 7).save(new CompoundTag());
            stone.putByte("Slot", (byte) 1);
            items.add(tnt);
            items.add(stone);
            CompoundTag be = new CompoundTag();
            be.put("Items", items);
            box.getOrCreateTag().put("BlockEntityTag", be);
            p.getInventory().setItem(2, box);

            if (BanEnforcement.sweepPlayer(p) != 0) helper.fail("a sweep with no bans removed something");
            force(server, entry("minecraft:tnt", EnumSet.of(BanKind.INVENTORY)));
            int removed = BanEnforcement.sweepPlayer(p);
            if (removed != 3) helper.fail("removed " + removed + " stacks, expected 3 (inventory, ender chest, the box's)");
            if (!p.getInventory().getItem(0).isEmpty()) helper.fail("the tnt stack stayed in slot 0");
            if (!p.getInventory().getItem(1).is(Items.STONE) || p.getInventory().getItem(1).getCount() != 3) helper.fail("the stone was touched");
            if (!p.getEnderChestInventory().getItem(0).isEmpty()) helper.fail("the ender chest kept its tnt");
            ItemStack boxAfter = p.getInventory().getItem(2);
            if (!boxAfter.is(Items.SHULKER_BOX)) helper.fail("the shulker box itself went");
            ListTag after = boxAfter.getTag().getCompound("BlockEntityTag").getList("Items", Tag.TAG_COMPOUND);
            if (after.size() != 1 || !ItemStack.of(after.getCompound(0)).is(Items.STONE)) helper.fail("the box holds " + after);
            if (BanEnforcement.sweepPlayer(p) != 0) helper.fail("a second sweep removed something more");
        } finally {
            clear(server);
        }
        helper.succeed();
    }

    /**
     * Slots another mod holds (trinkets) are swept with the inventory, through {@code inventory.ExtraSlots} (0.1.89): a
     * provider with a TNT and a stone in its slots loses the TNT to an inventory ban and keeps the stone.
     */
    @GameTest(template = FLOOR, batch = "camafy_bans_slots")
    public static void aBannedStackLeavesAnotherModsSlots(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        java.util.List<ItemStack> worn = new java.util.ArrayList<>(java.util.List.of(new ItemStack(Items.TNT), new ItemStack(Items.STONE)));
        net.camacraft.camafy.inventory.ExtraSlots.Provider provider = new net.camacraft.camafy.inventory.ExtraSlots.Provider() {
            @Override
            public java.util.List<ItemStack> copy(net.minecraft.server.level.ServerPlayer player) {
                java.util.List<ItemStack> out = new java.util.ArrayList<>();
                for (ItemStack stack : worn) out.add(stack.copy());
                return out;
            }

            @Override
            public void clear(net.minecraft.server.level.ServerPlayer player) {
                worn.clear();
            }

            @Override
            public int removeIf(net.minecraft.server.level.ServerPlayer player, java.util.function.Predicate<ItemStack> test) {
                int before = worn.size();
                worn.removeIf(test);
                return before - worn.size();
            }
        };
        net.camacraft.camafy.inventory.ExtraSlots.register(provider);
        try {
            FakePlayer p = fake(helper.getLevel(), "slots", Vec3.atCenterOf(helper.absolutePos(new BlockPos(1, 2, 1))));
            if (BanEnforcement.sweepPlayer(p) != 0 || worn.size() != 2) helper.fail("a sweep with no bans took something from the slots");
            force(server, entry("minecraft:tnt", EnumSet.of(BanKind.INVENTORY)));
            int removed = BanEnforcement.sweepPlayer(p);
            if (removed != 1) helper.fail("removed " + removed + " stacks from the slots, expected 1");
            if (worn.size() != 1 || !worn.get(0).is(Items.STONE)) helper.fail("the slots hold " + worn);
            java.util.List<ItemStack> copies = net.camacraft.camafy.inventory.ExtraSlots.copy(p);
            if (copies == null || copies.size() != 1 || !copies.get(0).is(Items.STONE)) helper.fail("the copies are " + copies);
        } finally {
            clear(server);
            worn.clear(); // the provider stays registered and empty: nothing for later tests to find
        }
        helper.succeed();
    }

    // ---- the ground and pickups -------------------------------------------------------------------------------------

    @GameTest(template = FLOOR, batch = "camafy_bans_ground")
    public static void aDroppedBannedItemNeverExistsAndOneOnTheGroundVanishesWhenTheBanIsMade(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        Vec3 at = Vec3.atCenterOf(helper.absolutePos(new BlockPos(2, 3, 2)));
        try {
            ItemEntity lying = new ItemEntity(level, at.x, at.y, at.z, new ItemStack(Items.TNT, 2));
            if (!level.addFreshEntity(lying)) helper.fail("a tnt item couldn't join the level with no ban");
            ItemEntity stone = new ItemEntity(level, at.x + 1, at.y, at.z, new ItemStack(Items.STONE, 2));
            if (!level.addFreshEntity(stone)) helper.fail("a stone item couldn't join the level");

            ItemBans.Flushed flushed = ItemBans.applyNow(server, new BanList(List.of(entry("minecraft:tnt", EnumSet.of(BanKind.PICKUP))), false, false), false);
            if (flushed.groundRemoved() < 1 || lying.isAlive()) helper.fail("the tnt on the ground wasn't removed when the ban was made: " + flushed + ", alive " + lying.isAlive());
            if (!stone.isAlive()) helper.fail("the stone on the ground went too");

            ItemEntity dropped = new ItemEntity(level, at.x, at.y, at.z, new ItemStack(Items.TNT, 1));
            if (level.addFreshEntity(dropped)) helper.fail("a dropped tnt joined the level under a pickup ban");
            ItemEntity stone2 = new ItemEntity(level, at.x + 2, at.y, at.z, new ItemStack(Items.STONE, 1));
            if (!level.addFreshEntity(stone2)) helper.fail("a stone couldn't be dropped beside the ban");

            // a pickup refused: an item made before the ban, never added to the level, touched by a player
            FakePlayer p = fake(level, "pick", at);
            ItemEntity held = new ItemEntity(level, at.x, at.y, at.z, new ItemStack(Items.TNT, 4));
            held.playerTouch(p);
            if (!p.getInventory().isEmpty()) helper.fail("the player picked a banned tnt up");
            if (!held.isRemoved()) helper.fail("the refused tnt item wasn't discarded");
            ItemEntity ok = new ItemEntity(level, at.x, at.y, at.z, new ItemStack(Items.STONE, 4));
            ok.playerTouch(p);
            if (p.getInventory().countItem(Items.STONE) != 4) helper.fail("the player couldn't pick up stone: " + p.getInventory().countItem(Items.STONE));
            stone.discard();
            stone2.discard();
        } finally {
            clear(server);
        }
        helper.succeed();
    }

    // ---- placing ----------------------------------------------------------------------------------------------------

    @GameTest(template = FLOOR, batch = "camafy_bans_place")
    public static void aBannedBlockIsNotPlacedAndIsOnceTheBanGoes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        BlockPos floor = helper.absolutePos(new BlockPos(2, 1, 2));
        helper.setBlock(new BlockPos(2, 1, 2), Blocks.STONE);
        helper.setBlock(new BlockPos(2, 2, 2), Blocks.AIR);
        FakePlayer p = fake(level, "place", Vec3.atCenterOf(floor).add(0, 1, 3));
        try {
            force(server, entry("minecraft:cobblestone", EnumSet.of(BanKind.PLACE)));
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COBBLESTONE, 4));
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false);
            InteractionResult r = p.getItemInHand(InteractionHand.MAIN_HAND).useOn(new UseOnContext(p, InteractionHand.MAIN_HAND, hit));
            if (!level.getBlockState(floor.above()).isAir()) helper.fail("the banned cobblestone was placed (" + r + ")");
            if (p.getItemInHand(InteractionHand.MAIN_HAND).getCount() != 4) helper.fail("the stack shrank though nothing was placed: " + p.getItemInHand(InteractionHand.MAIN_HAND));
            // another block item is placed fine
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STONE, 4));
            p.getItemInHand(InteractionHand.MAIN_HAND).useOn(new UseOnContext(p, InteractionHand.MAIN_HAND, hit));
            if (!level.getBlockState(floor.above()).is(Blocks.STONE)) helper.fail("stone couldn't be placed beside the ban: " + level.getBlockState(floor.above()));
            helper.setBlock(new BlockPos(2, 2, 2), Blocks.AIR);
            clear(server);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COBBLESTONE, 4));
            p.getItemInHand(InteractionHand.MAIN_HAND).useOn(new UseOnContext(p, InteractionHand.MAIN_HAND, hit));
            if (!level.getBlockState(floor.above()).is(Blocks.COBBLESTONE)) helper.fail("cobblestone wasn't placed once the ban went: " + level.getBlockState(floor.above()));
        } finally {
            clear(server);
            helper.setBlock(new BlockPos(2, 2, 2), Blocks.AIR);
        }
        helper.succeed();
    }

    // ---- what matches -----------------------------------------------------------------------------------------------

    @GameTest(template = FLOOR, batch = "camafy_bans_match")
    public static void anNbtBanHitsOnlyTheMatchingPotionAndTagsAndWildcardsMatchWithExceptions(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        try {
            CompoundTag harming = new CompoundTag();
            harming.putString("Potion", "minecraft:strong_harming");
            BanEntry potion = new BanEntry("minecraft:potion", BanKind.ALL, harming, List.of(), null, null, null);
            BanEntry planks = entry("#minecraft:planks", EnumSet.of(BanKind.INVENTORY));
            BanEntry wool = new BanEntry("minecraft:*_wool", EnumSet.of(BanKind.INVENTORY, BanKind.PICKUP), null, List.of("minecraft:white_wool"), null, null, null);
            ItemBans.applyNow(server, new BanList(List.of(potion, planks, wool), false, false), false);

            ItemStack strong = PotionUtils.setPotion(new ItemStack(Items.POTION), Potions.STRONG_HARMING);
            ItemStack healing = PotionUtils.setPotion(new ItemStack(Items.POTION), Potions.HEALING);
            if (!ItemBans.isBanned(strong, BanKind.INVENTORY, null)) helper.fail("the strong harming potion isn't banned");
            if (ItemBans.isBanned(healing, BanKind.INVENTORY, null)) helper.fail("the healing potion is banned");
            if (ItemBans.isBanned(new ItemStack(Items.POTION), BanKind.INVENTORY, null)) helper.fail("a plain potion is banned");
            if (!ItemBans.isBanned(new ItemStack(Items.OAK_PLANKS), BanKind.INVENTORY, null)) helper.fail("oak planks (#minecraft:planks) aren't banned");
            if (ItemBans.isBanned(new ItemStack(Items.OAK_PLANKS), BanKind.RECIPE, null)) helper.fail("oak planks are banned for recipes, only inventory was asked");
            if (ItemBans.isBanned(new ItemStack(Items.STONE), BanKind.INVENTORY, null)) helper.fail("stone is banned");
            if (!ItemBans.isBanned(new ItemStack(Items.RED_WOOL), BanKind.PICKUP, null)) helper.fail("red wool (minecraft:*_wool) isn't banned");
            if (ItemBans.isBanned(new ItemStack(Items.WHITE_WOOL), BanKind.PICKUP, null)) helper.fail("white wool is banned though excepted");
            if (ItemBans.isBanned(new ItemStack(Items.RED_WOOL), BanKind.USE, null)) helper.fail("red wool is banned for use");
            BanEntry behind = ItemBans.entryFor(strong, BanKind.USE);
            if (behind == null || !behind.item.equals("minecraft:potion")) helper.fail("the entry behind the potion ban: " + behind);

            // exemptions: an operator and a creative player
            BanList exempt = new BanList(List.of(wool), true, true);
            ItemBans.applyNow(server, exempt, false);
            FakePlayer op = fake(helper.getLevel(), "op", Vec3.atCenterOf(helper.absolutePos(new BlockPos(2, 3, 2))));
            // a fake player has no permission level and is in survival: banned
            if (!ItemBans.isBanned(new ItemStack(Items.RED_WOOL), BanKind.PICKUP, op)) helper.fail("a plain player is exempt without reason");
            if (!ItemBans.isBanned(new ItemStack(Items.RED_WOOL), BanKind.PICKUP, null)) helper.fail("nobody in particular is exempt");
        } finally {
            clear(server);
        }
        helper.succeed();
    }

    // ---- the file and the grammar -----------------------------------------------------------------------------------

    @GameTest(template = FLOOR, batch = "camafy_bans_file")
    public static void theFileRoundTripsAndTheKindsParse(GameTestHelper helper) {
        try {
            CompoundTag harming = new CompoundTag();
            harming.putString("Potion", "minecraft:strong_harming");
            BanList list = new BanList(List.of(
                    new BanEntry("minecraft:tnt", BanKind.ALL, null, List.of(), "griefing", "Camawama", "2026-11-02T18:40:00Z"),
                    new BanEntry("#forge:dusts/redstone", EnumSet.of(BanKind.RECIPE, BanKind.JEI), null, List.of(), null, null, null),
                    new BanEntry("securitycraft:*", EnumSet.of(BanKind.INVENTORY, BanKind.PICKUP, BanKind.PLACE), null, List.of("securitycraft:keycard_reader"), null, null, null),
                    new BanEntry("minecraft:potion", BanKind.ALL, harming, List.of(), null, null, null)), true, false);
            Path file = Files.createTempFile("camafy-itembans-test", ".json");
            try {
                if (!BanFile.write(file, list)) helper.fail("the file couldn't be written");
                BanFile.Read read = BanFile.read(file);
                if (!read.ok()) helper.fail("the file couldn't be read back: " + read.status() + " " + read.error());
                if (!read.list().sameAs(list)) helper.fail("the list read back differs:\n" + read.list().toJsonText() + "\nwas\n" + list.toJsonText());
                if (!read.list().exemptOps || read.list().exemptCreative) helper.fail("the exemptions didn't round-trip");
                BanEntry potion = read.list().entries().get(3);
                if (potion.nbt == null || !"minecraft:strong_harming".equals(potion.nbt.getString("Potion"))) helper.fail("the potion's nbt didn't round-trip: " + potion.nbt);
                if (!read.list().entries().get(2).except.equals(List.of("securitycraft:keycard_reader"))) helper.fail("except didn't round-trip");
                Files.writeString(file, "{ not json", StandardCharsets.UTF_8);
                if (BanFile.read(file).status() != BanFile.Status.BROKEN) helper.fail("a broken file read as something else");
                Files.delete(file);
                if (BanFile.read(file).status() != BanFile.Status.MISSING) helper.fail("a missing file read as something else");
            } finally {
                Files.deleteIfExists(file);
            }
            // the kinds' grammar and a hand-written file
            if (!BanKind.parse("all").equals(EnumSet.allOf(BanKind.class))) helper.fail("all");
            if (!BanKind.parse(null).equals(EnumSet.allOf(BanKind.class))) helper.fail("null means all");
            if (!BanKind.parse("recipe,jei").equals(EnumSet.of(BanKind.RECIPE, BanKind.JEI))) helper.fail("recipe,jei");
            if (!BanKind.parse("inventory pickup").equals(EnumSet.of(BanKind.INVENTORY, BanKind.PICKUP))) helper.fail("inventory pickup");
            try {
                BanKind.parse("recipe,bogus");
                helper.fail("a bad kind parsed");
            } catch (IllegalArgumentException expected) {
                if (!"bogus".equals(expected.getMessage())) helper.fail("the bad word wasn't named: " + expected.getMessage());
            }
            if (!"all".equals(BanKind.describe(BanKind.ALL)) || !"recipe,jei".equals(BanKind.describe(EnumSet.of(BanKind.JEI, BanKind.RECIPE)))) helper.fail("describe");
            BanList hand = BanList.fromJsonText("{\"bans\":[{\"item\":\"minecraft:tnt\",\"kinds\":\"recipe,jei\"},{\"item\":\"tnt_minecart\"}],\"exempt\":{\"ops\":true}}");
            if (hand.size() != 2 || !hand.entries().get(0).kinds.equals(EnumSet.of(BanKind.RECIPE, BanKind.JEI))) helper.fail("a kinds string: " + hand.entries());
            if (!hand.entries().get(1).kinds.equals(EnumSet.allOf(BanKind.class)) || !hand.exemptOps) helper.fail("defaults: " + hand.entries().get(1) + " " + hand.exemptOps);
            if (!hand.isBanned(new ItemStack(Items.TNT_MINECART), BanKind.PLACE)) helper.fail("a bare id isn't minecraft's");
            try {
                BanList.fromJsonText("{\"bans\":[{\"item\":\"not an id at all!\"}]}");
                helper.fail("a bad entry parsed");
            } catch (IllegalArgumentException expected) {
                if (!expected.getMessage().startsWith("entry 1")) helper.fail("the bad entry wasn't named: " + expected.getMessage());
            }
            // with and without: a replace by spec, a removal by item or by spec
            BanList a = BanList.EMPTY.with(new BanEntry("minecraft:tnt", EnumSet.of(BanKind.RECIPE), null, List.of(), null, null, null));
            BanList b = a.with(new BanEntry("minecraft:tnt", BanKind.ALL, null, List.of(), null, null, null));
            if (b.size() != 1 || !b.entries().get(0).kinds.equals(EnumSet.allOf(BanKind.class))) helper.fail("with() didn't replace: " + b.entries());
            BanList c = b.with(new BanEntry("minecraft:potion", BanKind.ALL, harming, List.of(), null, null, null));
            if (c.size() != 2 || c.without("minecraft:potion").size() != 1 || c.without("minecraft:potion" + harming).size() != 1 || c.without("minecraft:stone").size() != 2) {
                helper.fail("without(): " + c.without("minecraft:potion").size() + " " + c.without("minecraft:stone").size());
            }
        } catch (java.io.IOException e) {
            helper.fail("io: " + e);
        }
        helper.succeed();
    }
    // ---- staff who step past the bans (0.1.114) ---------------------------------------------------------------------

    /**
     * {@code BanBypass}: with the bypass on for one player the bans answer false for them alone (their stack survives
     * the sweep, their drop joins the level), the other player's stack is swept and their drop never joins; off
     * again, the stack goes at once.
     */
    @GameTest(template = FLOOR, batch = "camafy_bans_bypass")
    public static void aPlayerWhoBypassesTheBansKeepsABannedStackAndNobodyElseDoes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        FakePlayer staff = fake(level, "staff", Vec3.atCenterOf(helper.absolutePos(new BlockPos(2, 3, 2))));
        FakePlayer other = fake(level, "other", Vec3.atCenterOf(helper.absolutePos(new BlockPos(3, 3, 2))));
        try {
            staff.getInventory().setItem(0, new ItemStack(Items.TNT, 5));
            other.getInventory().setItem(0, new ItemStack(Items.TNT, 5));
            force(server, entry("minecraft:tnt", BanKind.ALL));
            if (!BanBypass.set(staff, true)) helper.fail("the bypass was not turned on");
            if (!BanBypass.applies(staff) || BanBypass.applies(other)) helper.fail("the bypass applies to the wrong player");
            if (ItemBans.isBanned(new ItemStack(Items.TNT), BanKind.USE, staff)) helper.fail("tnt is banned for use for the bypassing player");
            if (!ItemBans.isBanned(new ItemStack(Items.TNT), BanKind.USE, other)) helper.fail("tnt is not banned for the other player");
            if (!ItemBans.isBanned(new ItemStack(Items.TNT), BanKind.USE, null)) helper.fail("tnt is not banned for nobody in particular");
            if (BanEnforcement.sweepPlayer(staff) != 0 || staff.getInventory().getItem(0).getCount() != 5) helper.fail("the sweep took the bypassing player's tnt");
            if (BanEnforcement.sweepPlayer(other) != 1 || !other.getInventory().getItem(0).isEmpty()) helper.fail("the sweep left the other player's tnt");
            ItemEntity mine = new ItemEntity(level, staff.getX(), staff.getY() + 0.5, staff.getZ(), new ItemStack(Items.TNT, 1));
            mine.setThrower(staff.getUUID());
            if (!level.addFreshEntity(mine)) helper.fail("the bypassing player's drop never joined the level");
            ItemEntity theirs = new ItemEntity(level, other.getX(), other.getY() + 0.5, other.getZ(), new ItemStack(Items.TNT, 1));
            theirs.setThrower(other.getUUID());
            if (level.addFreshEntity(theirs)) helper.fail("the other player's drop joined the level");
            mine.discard();
            if (!BanBypass.set(staff, false) || BanBypass.applies(staff)) helper.fail("the bypass was not turned off");
            if (!staff.getInventory().getItem(0).isEmpty()) helper.fail("the tnt stayed after the bypass ended");
        } finally {
            BanBypass.clear();
            clear(server);
        }
        helper.succeed();
    }

    /** {@code BanMenu.rows}: every banned item once (a wildcard's items without its exception, an NBT entry's stack with its tag), sorted, cached; the search filter. */
    @GameTest(template = FLOOR, batch = "camafy_bans_menu")
    public static void theMenuListsEveryBannedItemOnceAndASearchNarrowsIt(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        try {
            CompoundTag harming = new CompoundTag();
            harming.putString("Potion", "minecraft:strong_harming");
            BanEntry tnt = new BanEntry("minecraft:tnt", BanKind.ALL, null, List.of(), "boom", "tests", null);
            BanEntry wool = new BanEntry("minecraft:*_wool", EnumSet.of(BanKind.JEI), null, List.of("minecraft:white_wool"), null, null, null);
            BanEntry potion = new BanEntry("minecraft:potion", BanKind.ALL, harming, List.of(), null, null, null);
            ItemBans.applyNow(server, new BanList(List.of(tnt, wool, potion), false, false), false);
            List<BanMenu.Row> rows = BanMenu.rows(ItemBans.current());
            long tnts = rows.stream().filter(r -> r.id().equals("minecraft:tnt")).count();
            long wools = rows.stream().filter(r -> r.id().endsWith("_wool")).count();
            long potions = rows.stream().filter(r -> r.id().equals("minecraft:potion")).count();
            if (tnts != 1 || wools != 15 || potions != 1) helper.fail("rows: " + tnts + " tnt, " + wools + " wool (15 without white), " + potions + " potion; " + rows.size() + " in all");
            BanMenu.Row t = rows.stream().filter(r -> r.id().equals("minecraft:tnt")).findFirst().orElseThrow();
            if (!"boom".equals(t.reason()) || !"tests".equals(t.by()) || !t.kinds().equals(BanKind.ALL)) helper.fail("the tnt row: " + t);
            BanMenu.Row pot = rows.stream().filter(r -> r.id().equals("minecraft:potion")).findFirst().orElseThrow();
            if (pot.stack().getTag() == null || !"minecraft:strong_harming".equals(pot.stack().getTag().getString("Potion"))) helper.fail("the potion row lost its tag: " + pot.stack().getTag());
            int red = BanMenu.filter(rows, "red wool").size(), boom = BanMenu.filter(rows, "boom").size(), jei = BanMenu.filter(rows, "jei").size();
            if (red != 1 || boom != 1 || jei != 15 || BanMenu.filter(rows, "  ") != rows) helper.fail("filter: " + red + " red wool, " + boom + " boom, " + jei + " jei");
            if (BanMenu.rows(ItemBans.current()) != rows) helper.fail("the rows were built again for the same list");
        } finally {
            clear(server);
        }
        helper.succeed();
    }
}
