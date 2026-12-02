package net.camacraft.camafy.client.compat.ironsspellbooks;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.lang.reflect.Method;

/**
 * What the mana display reads from Iron's Spells 'n Spellbooks on the client, by reflection (Camafy neither needs
 * Iron's to compile nor to be installed): the local player's mana as Iron's last synced it ({@code ClientMagicData}),
 * the {@code irons_spellbooks:max_mana} attribute, whether a cast is under way, whether a hand holds a magic item (Iron's
 * own test for its contextual mana bar: a {@code CastingItem}, or a spell container that needn't be equipped) and what
 * the selected spell of the spell bar costs. Asked once per client tick, never per frame.
 *
 * @since 0.1.139
 */
final class IronsManaReader {
    private static Method getPlayerMana, isCasting, getSelectionManager, getSelectedSpellData, getSelection, getSpell,
            getLevel, getManaCost, getSpellId, isSpellContainer, containerGet, mustEquip;
    private static java.lang.reflect.Field selectionSlot;
    /** Iron's spell wheel ({@code SpellWheelOverlay.instance} and its {@code active}); null when shaped otherwise. */
    private static java.lang.reflect.Field wheelInstance, wheelActive;
    private static Method getGlobalSelectionIndex;
    private static Class<?> castingItem, scroll;
    private static String mainHandSlot = "mainhand", offHandSlot = "offhand";
    private static Attribute maxMana;
    private static boolean failed;

    /** The last hand stack tested and its answer: a held stack is the same object tick after tick. */
    private static final ItemStack[] lastStack = new ItemStack[2];
    private static final boolean[] lastAnswer = new boolean[2];

    private IronsManaReader() {}

    /** Looks everything up; false (logged once) when Iron's is missing or shaped differently. */
    static boolean init() {
        try {
            Class<?> data = Class.forName("io.redspace.ironsspellbooks.player.ClientMagicData");
            getPlayerMana = data.getMethod("getPlayerMana");
            isCasting = data.getMethod("isCasting");
            getSelectionManager = data.getMethod("getSpellSelectionManager");
            Class<?> manager = Class.forName("io.redspace.ironsspellbooks.api.magic.SpellSelectionManager");
            getSelectedSpellData = manager.getMethod("getSelectedSpellData");
            getSelection = manager.getMethod("getSelection");
            Class<?> option = Class.forName("io.redspace.ironsspellbooks.api.magic.SpellSelectionManager$SelectionOption");
            selectionSlot = option.getField("slot");
            mainHandSlot = String.valueOf(manager.getField("MAINHAND").get(null));
            offHandSlot = String.valueOf(manager.getField("OFFHAND").get(null));
            Class<?> spellData = Class.forName("io.redspace.ironsspellbooks.api.spells.SpellData");
            getSpell = spellData.getMethod("getSpell");
            getLevel = spellData.getMethod("getLevel");
            Class<?> spell = Class.forName("io.redspace.ironsspellbooks.api.spells.AbstractSpell");
            getManaCost = spell.getMethod("getManaCost", int.class);
            getSpellId = spell.getMethod("getSpellId");
            Class<?> container = Class.forName("io.redspace.ironsspellbooks.api.spells.ISpellContainer");
            isSpellContainer = container.getMethod("isSpellContainer", ItemStack.class);
            containerGet = container.getMethod("get", ItemStack.class);
            mustEquip = container.getMethod("mustEquip");
            getGlobalSelectionIndex = manager.getMethod("getGlobalSelectionIndex");
            try {
                Class<?> wheel = Class.forName("io.redspace.ironsspellbooks.gui.overlays.SpellWheelOverlay");
                wheelInstance = wheel.getField("instance");
                wheelActive = wheel.getField("active");
            } catch (ReflectiveOperationException e) {
                wheelInstance = wheelActive = null;
            }
            castingItem = Class.forName("io.redspace.ironsspellbooks.item.CastingItem");
            try {
                scroll = Class.forName("io.redspace.ironsspellbooks.item.Scroll");
            } catch (ClassNotFoundException e) {
                scroll = null;
            }
            maxMana = ForgeRegistries.ATTRIBUTES.getValue(ResourceLocation.fromNamespaceAndPath("irons_spellbooks", "max_mana"));
            if (maxMana == null) throw new IllegalStateException("no irons_spellbooks:max_mana attribute");
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed = true;
            LogOnce.warn(Camafy.LOGGER, "camafy:mana_hud/init",
                    "[Camafy] mana display: Iron's Spells 'n Spellbooks isn't shaped as expected, Iron's own mana bar stays ({})", e.toString());
            return false;
        }
    }

    /** Whether Iron's spell wheel is open (false when it can't be read). */
    static boolean spellWheelOpen() {
        if (wheelInstance == null) return false;
        try {
            Object wheel = wheelInstance.get(null);
            return wheel != null && wheelActive.getBoolean(wheel);
        } catch (IllegalAccessException | RuntimeException e) {
            return false;
        }
    }

    /** The spell bar's selected entry (its global index), or -1 with none. */
    static int selectionIndex() {
        try {
            Object manager = getSelectionManager.invoke(null);
            return manager == null ? -1 : (int) getGlobalSelectionIndex.invoke(manager);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return -1;
        }
    }

    static boolean failed() {
        return failed;
    }

    /** The local player's mana as Iron's last synced it. */
    static int mana() {
        try {
            return (int) getPlayerMana.invoke(null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0;
        }
    }

    static int maxMana(Player player) {
        return (int) player.getAttributeValue(maxMana);
    }

    static boolean casting() {
        try {
            return (boolean) isCasting.invoke(null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** Iron's test for its contextual bar: a hand holds a casting item, or a spell container that needn't be worn. */
    static boolean holdingMagicItem(Player player) {
        return holds(player, InteractionHand.MAIN_HAND, 0) || holds(player, InteractionHand.OFF_HAND, 1);
    }

    private static boolean holds(Player player, InteractionHand hand, int i) {
        ItemStack stack = player.getItemInHand(hand);
        if (stack.isEmpty()) return false;
        if (stack == lastStack[i]) return lastAnswer[i];
        boolean answer;
        try {
            if (castingItem.isInstance(stack.getItem())) {
                answer = true;
            } else if ((boolean) isSpellContainer.invoke(null, stack)) {
                Object container = containerGet.invoke(null, stack);
                answer = container != null && !(boolean) mustEquip.invoke(container);
            } else {
                answer = false;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            answer = false;
        }
        lastStack[i] = stack;
        lastAnswer[i] = answer;
        return answer;
    }

    /**
     * The mana the spell bar's selected spell would take for one cast, or 0 with nothing selected, Iron's "none" spell,
     * or a scroll (which is spent instead of mana).
     */
    static int selectedSpellCost(Player player) {
        try {
            Object manager = getSelectionManager.invoke(null);
            if (manager == null) return 0;
            Object data = getSelectedSpellData.invoke(manager);
            if (data == null) return 0;
            Object spell = getSpell.invoke(data);
            if (spell == null) return 0;
            String id = (String) getSpellId.invoke(spell);
            if (id == null || id.endsWith(":none")) return 0;
            if (scroll != null && fromScroll(player, getSelection.invoke(manager))) return 0;
            int level = (int) getLevel.invoke(data);
            return Math.max(0, (int) getManaCost.invoke(spell, level));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0;
        }
    }

    private static boolean fromScroll(Player player, @Nullable Object selection) throws IllegalAccessException {
        if (selection == null) return false;
        Object slot = selectionSlot.get(selection);
        if (mainHandSlot.equals(slot)) return scroll.isInstance(player.getMainHandItem().getItem());
        if (offHandSlot.equals(slot)) return scroll.isInstance(player.getOffhandItem().getItem());
        return false;
    }
}
