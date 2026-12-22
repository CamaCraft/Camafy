package net.camacraft.camafy.client.bans;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.bans.BanKind;
import net.camacraft.camafy.bans.BanList;
import net.camacraft.camafy.bans.BanRecipes;
import net.camacraft.camafy.bans.ItemBans;
import net.camacraft.camafy.compat.ModPresence;
import net.minecraft.client.ClientRecipeBook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.recipebook.RecipeUpdateListener;
import net.minecraft.client.searchtree.SearchRegistry;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackLinkedSet;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Set;

/**
 * The client half of item bans: the list a server sends ({@code camafy:bans}, one packet per batch of changes) kept
 * as this client's copy; then, once per batch, the {@code creative} kind (banned stacks taken out of each tab's
 * contents as the tab finishes building, through {@code mixin.client.bans.CreativeModeTabBansMixin}, and every built
 * tab filtered again), the recipe book's collections built again from the filtered recipe lookups (the recipes
 * themselves stay: {@code bans.BanRecipes}), and the {@code jei} kind handed to {@code client.compat.jei.JeiBans} when
 * JEI is loaded. In single player the client and its server share one list, so the sent copy only triggers these.
 *
 * @since 0.1.70
 */
public final class BansClient {
    private static boolean jei;
    private static int tabsFiltered;
    private static int droppedFromTabs;

    private BansClient() {
    }

    public static void init(IEventBus forge, IEventBus mod) {
        jei = ModPresence.isLoaded("jei");
        BanRecipes.clientRegistryAccess = () -> {
            Minecraft mc = Minecraft.getInstance();
            return mc.level == null ? null : mc.level.registryAccess();
        };
        forge.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            Minecraft mc = Minecraft.getInstance();
            // Forge posts this event from every Minecraft.clearLevel, also the one that starts loading a single-player world
            // (no player yet, the integrated server not yet made): clearing then wiped the list the world's data-pack load
            // had just read, which the client shares with its integrated server, and the world ran without its bans
            // (0.1.106). Only a session that had a player and was not single player hands its copy back.
            if (e.getPlayer() != null && !mc.hasSingleplayerServer()) {
                ItemBans.setClientList(BanList.EMPTY);
                net.camacraft.camafy.bans.BanBypass.forget(e.getPlayer().getUUID()); // the server's word on the bypass ends with the session (0.1.114)
                net.camacraft.camafy.bans.BanGroupBypass.forget(e.getPlayer().getUUID());
            }
            MatchViewClient.clear(); // a match view never outlives the session
        });
    }

    /**
     * A list from the server (JSON text), with whether the bans are bypassed for this player ({@code BanBypass},
     * 0.1.114: with it on, nothing is left out of the tabs or JEI for them), on the client thread.
     */
    public static void onList(String json, boolean bypass) {
        onList(json, bypass, java.util.List.of());
    }

    /** The same, with the groups a permission lets this player past (0.1.141, {@code BanGroupBypass}). */
    public static void onList(String json, boolean bypass, java.util.List<String> groups) {
        BanList list;
        try {
            list = BanList.fromJsonText(json);
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] item bans: a list from the server couldn't be read: {}", e.toString());
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!mc.hasSingleplayerServer()) ItemBans.setClientList(list);
        if (mc.player != null) {
            net.camacraft.camafy.bans.BanBypass.setLocal(mc.player.getUUID(), bypass);
            // in single player the integrated server already holds this player's groups in the same map
            if (!mc.hasSingleplayerServer()) net.camacraft.camafy.bans.BanGroupBypass.setLocal(mc.player.getUUID(), new java.util.LinkedHashSet<>(groups));
        }
        long t0 = System.nanoTime();
        tabsFiltered = 0;
        droppedFromTabs = 0;
        rebuildTabs(mc);
        long t1 = System.nanoTime();
        refreshRecipeBook(mc);
        long t2 = System.nanoTime();
        if (jei) net.camacraft.camafy.client.compat.jei.JeiBans.apply(ItemBans.current());
        net.camacraft.camafy.client.compat.jei.start.ServerRules.bansArrived(); // JEI's start waits for them (0.1.165)
        long t3 = System.nanoTime();
        Camafy.LOGGER.info("[Camafy] item bans: {} from the server{}{}; {} creative tab(s) filtered, {} entries left out ({} ms), recipe book {} ms, JEI {} ms",
                ItemBans.current(), bypass ? ", bypassed for this player" : "", groups.isEmpty() ? "" : ", groups bypassed " + groups, tabsFiltered, droppedFromTabs, (t1 - t0) / 1_000_000, (t2 - t1) / 1_000_000, (t3 - t2) / 1_000_000);
    }

    /** A tab's two sets without the banned stacks. */
    public record Filtered(Collection<ItemStack> display, Set<ItemStack> search) {
    }

    /**
     * The tab's contents without the stacks banned from the creative tabs, or null when nothing is to be dropped (the
     * mixin then shows the tab as built). Called at the end of every {@code CreativeModeTab.buildContents} and again
     * for every built tab when the list changes.
     */
    public static @Nullable Filtered filterTab(Collection<ItemStack> display, Set<ItemStack> search) {
        BanList list = ItemBans.current();
        boolean bans = ItemBans.enabled() && list.has(BanKind.CREATIVE);
        if ((!bans && !net.camacraft.camafy.enchant.EnchantControl.hidesAnything()) || display == null || search == null) return null;
        Player player = Minecraft.getInstance().player;
        int dropped = 0;
        Set<ItemStack> keptDisplay = ItemStackLinkedSet.createTypeAndTagSet();
        for (ItemStack stack : display) {
            if (ItemBans.isBanned(stack, BanKind.CREATIVE, player)) dropped++;
            else keptDisplay.add(stack);
        }
        Set<ItemStack> keptSearch = ItemStackLinkedSet.createTypeAndTagSet();
        for (ItemStack stack : search) {
            if (ItemBans.isBanned(stack, BanKind.CREATIVE, player)) dropped++;
            else keptSearch.add(stack);
        }
        tabsFiltered++;
        if (dropped == 0) return null;
        droppedFromTabs += dropped;
        return new Filtered(keptDisplay, keptSearch);
    }

    /**
     * Filters every built tab again against the list in force (a tab never built yet is filtered when it is built).
     * No rebuild: a rebuild with unchanged parameters returns at once from a cache in the pack, so the tabs keep their
     * contents as built and filter from those (the mixin's {@link BannableTab}).
     */
    public static void rebuildTabs(Minecraft mc) {
        if (mc.level == null || mc.player == null) return;
        try {
            for (CreativeModeTab tab : CreativeModeTabs.allTabs()) {
                if (tab instanceof BannableTab bannable) bannable.camafy$refilter();
            }
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] item bans: the creative tabs couldn't be filtered: {}", e.toString());
        }
    }

    /**
     * The recipe book's collections built again from the filtered lookups and its search tree too, and an open
     * recipe-book screen told, as vanilla does on a recipes update (without Forge's recipes-updated event: JEI starts
     * over on that one).
     */
    public static void refreshRecipeBook(Minecraft mc) {
        if (mc.level == null || mc.player == null) return;
        try {
            ClientRecipeBook book = mc.player.getRecipeBook();
            book.setupCollections(mc.level.getRecipeManager().getRecipes(), mc.level.registryAccess());
            mc.populateSearchTree(SearchRegistry.RECIPE_COLLECTIONS, book.getCollections());
            if (mc.screen instanceof RecipeUpdateListener listener) listener.recipesUpdated();
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] item bans: the recipe book couldn't be refreshed: {}", e.toString());
        }
    }

    /** Whether JEI is loaded (the jei kind has something to do on this client). */
    public static boolean hasJei() {
        return jei;
    }
}
