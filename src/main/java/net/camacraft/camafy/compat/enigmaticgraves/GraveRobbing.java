package net.camacraft.camafy.compat.enigmaticgraves;

import net.camacraft.camafy.Camafy;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Graves in CamaCraft Frontiers' Warzone can be robbed (0.1.107, {@code graves.warzoneRobbing}). Enigmatic Graves
 * lets only a grave's owner open it, everywhere and for ever. In the Warzone, once the owner has left their grave for
 * {@code graves.robbableAfterHours} of real time (24), another player's right click takes {@code graves.robShare}
 * (half) of each stack of materials in it, and the grave keeps the rest for its owner.
 *
 * <p><b>What can be taken</b> ({@link #spoils}): stacks of the main inventory and the drops no slot held, whose item has
 * no durability, no enchantment, no custom name and no items inside it (a filled shulker box, a backpack): raw
 * materials, ores, ingots, gems, blocks, food, potions, books. Never what was worn (armour), held in the off hand or
 * in a Curios slot, never tools, weapons or armour, never the experience. {@code #camafy:grave_spoils} adds items that
 * can always be taken (from the main inventory), {@code #camafy:grave_keeps} items that never can. A share of each stack
 * rather than whole stacks: a robber who finds an abandoned grave gains, an owner who comes back late still finds
 * their gear and half their materials; an odd item goes by chance, so a single one is taken half the time. The first
 * robber takes the share and the grave is then robbed ({@code graves.robOnce}).
 *
 * <p>The question is asked on Forge's entity-interact event at a low priority, after claim mods (Open Parties and
 * Claims protects what lies in a claim, a faction's land in the Warzone too) have had their say; a cancelled click
 * never reaches it. The zone is Frontiers' answer for the grave's place (by reflection: Frontiers builds on Camafy,
 * not the other way; a ship's shipyard place is taken to the ship's place by Frontiers itself). Without Frontiers, or
 * in a world without zones, no grave is robbed. A machine (a fake player: a deployer, a turtle) never robs.
 *
 * <p>The grave's age is its own record ({@code CamafyGrave.Made} in the entity's data, epoch milliseconds, from Enigmatic
 * Graves' death record when there is one), so a restart doesn't reset it. The mod's copy of the death for
 * {@code /restoregrave} is changed with the grave, so the command can't give the robbed items back a second time.
 */
final class GraveRobbing {
    private static final TagKey<Item> SPOILS = ItemTags.create(new ResourceLocation("camafy", "grave_spoils"));
    private static final TagKey<Item> KEEPS = ItemTags.create(new ResourceLocation("camafy", "grave_keeps"));
    /** How deep an item's data is searched for items inside it. */
    private static final int CONTENT_DEPTH = 8;

    private static volatile boolean zonesLooked;
    @Nullable
    private static Method zoneAt;

    private GraveRobbing() {}

    static void onInteract(PlayerInteractEvent.EntityInteract event) {
        Entity target = event.getTarget();
        if (!(event.getEntity() instanceof ServerPlayer player) || !GraveAccess.isGrave(target)) return;
        if (!GraveConfig.warzoneRobbing()) return;
        UUID owner = GraveAccess.owner(target);
        if (owner == null || owner.equals(player.getUUID())) return;               // the owner: the mod hands everything back
        if (player.isSpectator() || player.isCreative()) return;                     // a creative player's grave finder is the mod's
        if (player instanceof FakePlayer && !GraveConfig.fakeRobbers()) return;
        if (!(target.level() instanceof ServerLevel level) || !inWarzone(level, target.position())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (event.getHand() != InteractionHand.MAIN_HAND) return;                    // one try a click, not one a hand

        CompoundTag mark = Graves.mark(target);
        String ownerName = GraveAccess.ownerName(target);
        if (GraveConfig.robOnce() && mark.hasUUID("RobbedBy")) {
            player.sendSystemMessage(Component.literal(ownerName + "'s grave has been robbed already.").withStyle(ChatFormatting.GRAY));
            return;
        }
        long waited = System.currentTimeMillis() - Graves.madeAt(target);
        long needed = GraveConfig.robbableAfterMillis();
        if (waited < needed) {
            player.sendSystemMessage(Component.literal("This is " + ownerName + "'s grave. In the Warzone it can be robbed in "
                    + duration(needed - waited) + ".").withStyle(ChatFormatting.GRAY));
            return;
        }
        rob(level, target, player, owner, ownerName, mark);
    }

    private static void rob(ServerLevel level, Entity grave, ServerPlayer robber, UUID owner, String ownerName, CompoundTag mark) {
        List<ItemStack> taken = new ArrayList<>();
        Object robbedData = null;
        try {
            RandomSource random = robber.getRandom();
            double share = GraveConfig.robShare();
            for (Object data : GraveAccess.contents(grave)) {
                if (!GraveAccess.inventoryData.isInstance(data)) continue;            // experience, Curios: never
                robbedData = data;
                ListTag slots = GraveAccess.slots(data);
                for (int i = 0; i < slots.size(); i++) {
                    CompoundTag slot = slots.getCompound(i);
                    int index = slot.getByte("Slot") & 255;
                    if (index >= 36) continue;                                        // armour (100-103), off hand (150)
                    ItemStack stack = ItemStack.of(slot);
                    int n = share(stack, share, random);
                    if (n <= 0) continue;
                    taken.add(stack.copyWithCount(n));
                    if (n >= stack.getCount()) {
                        slots.remove(i--);
                    } else {
                        CompoundTag rest = stack.copyWithCount(stack.getCount() - n).save(new CompoundTag());
                        rest.putByte("Slot", (byte) index);
                        slots.set(i, rest);
                    }
                }
                List<ItemStack> loose = GraveAccess.remaining(data);
                for (int i = 0; i < loose.size(); i++) {
                    ItemStack stack = loose.get(i);
                    int n = share(stack, share, random);
                    if (n <= 0) continue;
                    taken.add(stack.copyWithCount(n));
                    stack.shrink(n);
                    if (stack.isEmpty()) loose.remove(i--);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] the grave of {} could not be robbed: {}", ownerName, e.toString());
            robber.sendSystemMessage(Component.literal("This grave can't be opened.").withStyle(ChatFormatting.GRAY));
            return;
        }
        mark.putUUID("RobbedBy", robber.getUUID());
        mark.putString("RobbedByName", robber.getGameProfile().getName());
        mark.putLong("RobbedAt", System.currentTimeMillis());
        if (robbedData != null) keepRecordInStep(level, grave, owner, robbedData);

        int count = 0;
        for (ItemStack stack : taken) {
            count += stack.getCount();
            ItemStack give = stack.copy();
            if (!robber.getInventory().add(give) && !give.isEmpty()) robber.drop(give, false);
        }
        String where = grave.blockPosition().toShortString() + " in " + level.dimension().location();
        if (count == 0) {
            robber.sendSystemMessage(Component.literal("There was nothing in " + ownerName + "'s grave you could take.").withStyle(ChatFormatting.GRAY));
        } else {
            robber.sendSystemMessage(Component.literal("You robbed " + ownerName + "'s grave: " + count + " item" + (count == 1 ? "" : "s")
                    + " in " + taken.size() + " stack" + (taken.size() == 1 ? "" : "s") + ".").withStyle(ChatFormatting.GOLD));
            ServerPlayer victim = level.getServer().getPlayerList().getPlayer(owner);
            if (victim != null) {
                victim.sendSystemMessage(Component.literal(robber.getGameProfile().getName() + " robbed your grave at " + where
                        + ". What they couldn't take is still in it.").withStyle(ChatFormatting.RED));
            }
        }
        Camafy.LOGGER.info("[Camafy] {} robbed the grave of {} at {}: {} item(s) in {} stack(s)",
                robber.getGameProfile().getName(), ownerName, where, count, taken.size());
    }

    /**
     * The mod's own copy of this death (for {@code /restoregrave}) is the same record from now on, so the command gives
     * back what the grave still holds, not what was taken from it.
     */
    private static void keepRecordInStep(ServerLevel level, Entity grave, UUID owner, Object robbedData) {
        try {
            Object record = GraveAccess.record(level, owner, grave.getUUID());
            if (record == null) return;
            List<Object> data = GraveAccess.recordData(record);
            for (int i = 0; i < data.size(); i++) {
                if (GraveAccess.inventoryData.isInstance(data.get(i)) && data.get(i) != robbedData) data.set(i, robbedData);
            }
            GraveAccess.recordsChanged(level);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] the death record of the robbed grave of {} was not updated: {}", owner, e.toString());
        }
    }

    /** How many of this stack a robber takes: the share, an odd part by chance; 0 for what is never taken. */
    private static int share(ItemStack stack, double share, RandomSource random) {
        if (!spoils(stack) || share <= 0.0) return 0;
        double exact = stack.getCount() * share;
        int n = (int) Math.floor(exact);
        if (random.nextDouble() < exact - n) n++;
        return Math.min(n, stack.getCount());
    }

    /** Whether a stack is a material a robber may take a share of (see the class comment). */
    static boolean spoils(ItemStack stack) {
        if (stack.isEmpty() || stack.is(KEEPS)) return false;
        if (stack.is(SPOILS)) return true;
        if (stack.isDamageableItem() || stack.isEnchanted() || stack.hasCustomHoverName()) return false;
        return !(stack.hasTag() && holdsItems(stack.getTag(), 0));
    }

    /** An item record (a compound with an id and a count) anywhere in the data: the item holds other items. */
    private static boolean holdsItems(Tag tag, int depth) {
        if (depth > CONTENT_DEPTH) return false;
        if (tag instanceof CompoundTag c) {
            if (depth > 0 && c.contains("id", Tag.TAG_STRING) && (c.contains("Count") || c.contains("count"))) return true;
            for (String key : c.getAllKeys()) {
                Tag inner = c.get(key);
                if ((inner instanceof CompoundTag || inner instanceof ListTag) && holdsItems(inner, depth + 1)) return true;
            }
        } else if (tag instanceof ListTag l) {
            for (Tag inner : l) {
                if ((inner instanceof CompoundTag || inner instanceof ListTag) && holdsItems(inner, depth + 1)) return true;
            }
        }
        return false;
    }

    /** Whether this place is in Frontiers' Warzone (false without Frontiers or zones). */
    static boolean inWarzone(ServerLevel level, Vec3 at) {
        if (!zonesLooked) {
            synchronized (GraveRobbing.class) {
                if (!zonesLooked) {
                    try {
                        if (net.minecraftforge.fml.ModList.get().isLoaded("frontiers")) {
                            zoneAt = Class.forName("net.camacraft.frontiers.api.FrontiersApi")
                                    .getMethod("zoneAt", net.minecraft.world.level.Level.class, Vec3.class);
                        }
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                        Camafy.LOGGER.warn("[Camafy] Frontiers' zones can't be asked; no grave is robbed: {}", e.toString());
                    }
                    zonesLooked = true;
                }
            }
        }
        if (zoneAt == null) return false;
        try {
            Object zone = zoneAt.invoke(null, level, at);
            return zone instanceof Enum<?> e && e.name().equals("WARZONE");
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    private static String duration(long millis) {
        long minutes = Math.max(1L, (millis + 59_999L) / 60_000L);
        long hours = minutes / 60;
        minutes %= 60;
        if (hours == 0) return minutes + " min";
        return String.format(Locale.ROOT, "%d h %02d min", hours, minutes);
    }
}
