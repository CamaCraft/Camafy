package net.camacraft.camafy.bans;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.permission.Permissions;
import net.camacraft.camafy.screen.ScreenDef;
import net.camacraft.camafy.screen.ScreenEvent;
import net.camacraft.camafy.screen.Screens;
import net.camacraft.camafy.screen.ServerScreens;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@code /itemban menu} (0.1.114): every banned item on a staff member's screen (a Camafy server screen in the
 * dashboard look), with its icon, name, id, kinds, who banned it and why, a search box that narrows the list as it
 * is typed, pages of {@link #PAGE}, and a Take button per item (one, or a stack; a click on the item itself takes one,
 * a right click a stack). Taking turns the bans off for that player ({@link BanBypass}: the inventory sweep would take
 * the item back within a second otherwise), which a button on the screen also switches. The server resolves the
 * banned items itself from the registry (an entry's wildcard or tag becomes every item it covers, an NBT entry the
 * stack with that tag), keeps each viewer's list, and reads a click as an index into its own list, never as an item id
 * from the client; the permission is asked again for every click. {@code /itemban take <item> [count]} gives one
 * without the screen.
 *
 * @since 0.1.114
 */
public final class BanMenu {
    public static final String SCREEN = "camafy_itemban_menu";
    /** Items shown per page. */
    public static final int PAGE = 40;
    /** The permission that opens the menu, takes items and bypasses the bans ({@code camafy.command.itemban.take}, operator level 3). */
    public static final String PERMISSION = "command.itemban.take";
    private static final int CARD_WIDTH = 300;

    /** One banned item as the menu shows it; {@code haystack} is what a search matches against, lower case. */
    public record Row(ItemStack stack, String id, String name, Set<BanKind> kinds, @Nullable String reason, @Nullable String by, String haystack) {
        public boolean matches(String[] words) {
            for (String w : words) if (!haystack.contains(w)) return false;
            return true;
        }
    }

    /** What a viewer sees: the rows of the list revision the screen was built from, the search, the page, a status line. */
    private record View(int revision, List<Row> rows, String query, int page, @Nullable String status, boolean statusOk) {
        View with(String query, int page, @Nullable String status, boolean ok) {
            return new View(revision, rows, query, page, status, ok);
        }
    }

    private static final Map<UUID, View> VIEWERS = new ConcurrentHashMap<>();
    private static List<Row> cachedRows = List.of();
    private static int cachedRevision = -1;
    private static @Nullable BanList cachedList;

    private BanMenu() {
    }

    // ---- the rows ---------------------------------------------------------------------------------------------------

    /**
     * Every item the list bans, once each, by name: each registered item that any entry covers (a plain stack), and
     * for an entry with NBT the stack with that tag. Cached per list.
     */
    public static synchronized List<Row> rows(BanList list) {
        int revision = ItemBans.revision();
        if (cachedList == list && cachedRevision == revision) return cachedRows;
        List<Row> out = new ArrayList<>();
        if (!list.isEmpty()) {
            List<BanEntry> nbt = new ArrayList<>();
            for (BanEntry e : list.entries()) if (!e.plain()) nbt.add(e);
            Set<String> seen = new HashSet<>();
            for (Map.Entry<net.minecraft.resources.ResourceKey<Item>, Item> reg : ForgeRegistries.ITEMS.getEntries()) {
                Item item = reg.getValue();
                String id = reg.getKey().location().toString();
                ItemStack plain = new ItemStack(item);
                Set<BanKind> kinds = list.kindsOf(plain);
                if (!kinds.isEmpty() && seen.add(id)) out.add(row(list, plain, id, kinds));
                for (BanEntry e : nbt) {
                    if (!e.matchesItem(item)) continue;
                    ItemStack tagged = new ItemStack(item);
                    tagged.setTag(e.nbt.copy());
                    Set<BanKind> k = list.kindsOf(tagged);
                    if (!k.isEmpty() && seen.add(id + e.nbt)) out.add(row(list, tagged, id, k));
                }
            }
            out.sort(Comparator.comparing((Row r) -> r.name.toLowerCase(Locale.ROOT)).thenComparing(r -> r.id));
        }
        cachedRows = List.copyOf(out);
        cachedRevision = revision;
        cachedList = list;
        return cachedRows;
    }

    private static Row row(BanList list, ItemStack stack, String id, Set<BanKind> kinds) {
        BanEntry entry = null;
        for (BanKind k : kinds) {
            entry = list.firstMatching(stack, k);
            if (entry != null) break;
        }
        String name = stack.getHoverName().getString();
        String reason = entry == null ? null : entry.reason;
        String by = entry == null ? null : entry.by;
        String hay = (name + " " + id + " " + kindsText(kinds) + " " + (reason == null ? "" : reason) + " " + (by == null ? "" : by)).toLowerCase(Locale.ROOT);
        return new Row(stack, id, name, kinds, reason, by, hay);
    }

    /** {@code all}, or the kinds' keys with spaces after the commas. */
    public static String kindsText(Set<BanKind> kinds) {
        return BanKind.describe(kinds).replace(",", ", ");
    }

    /** The rows a search keeps: every word of the query somewhere in the row's name, id, kinds, reason or who. */
    public static List<Row> filter(List<Row> rows, String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return rows;
        String[] words = q.split("\\s+");
        List<Row> out = new ArrayList<>();
        for (Row r : rows) if (r.matches(words)) out.add(r);
        return out;
    }

    // ---- opening and drawing ----------------------------------------------------------------------------------------

    /** Opens the menu for a player who has the permission (checked by the command). */
    public static boolean open(ServerPlayer p) {
        BanList list = ItemBans.current();
        return show(p, new View(ItemBans.revision(), rows(list), "", 0, ItemBans.enabled() ? null : ItemBanCommand.message("disabled").getString(), false));
    }

    private static boolean show(ServerPlayer p, View v) {
        VIEWERS.put(p.getUUID(), v);
        ServerScreens.Shown shown = ServerScreens.open(p, build(p, v), BanMenu::handle, false);
        if (shown == ServerScreens.Shown.NONE) {
            VIEWERS.remove(p.getUUID());
            p.sendSystemMessage(ItemBanCommand.message("menu.noScreen").withStyle(ChatFormatting.RED));
            return false;
        }
        return true;
    }

    private static MutableComponent grey(String s) {
        return Component.literal(s).withStyle(ChatFormatting.GRAY);
    }

    static ScreenDef build(ServerPlayer p, View v) {
        List<Row> hits = filter(v.rows, v.query);
        int pages = Math.max(1, (hits.size() + PAGE - 1) / PAGE);
        int page = Math.max(0, Math.min(v.page, pages - 1));
        boolean bypass = BanBypass.applies(p);
        List<Screens.El> body = new ArrayList<>();
        body.add(Screens.row(
                Screens.input("search", 64).set("hint", ItemBanCommand.message("menu.search")).value(v.query).width(CARD_WIDTH).submitOnChange(),
                Screens.button("bypass", ItemBanCommand.message(bypass ? "menu.bypass.on" : "menu.bypass.off")).style(bypass ? "primary" : "normal")
                        .tooltip(ItemBanCommand.message("menu.bypassTip")).width(136).submit()
        ).set("align", "start"));
        if (v.status != null && !v.status.isEmpty()) {
            body.add(Screens.text(Component.literal(v.status).withStyle(v.statusOk ? ChatFormatting.GREEN : ChatFormatting.RED)).id("status"));
        }
        List<Screens.El> rows = new ArrayList<>();
        for (int i = page * PAGE; i < hits.size() && i < (page + 1) * PAGE; i++) {
            Row r = hits.get(i);
            int index = v.rows.indexOf(r);
            List<Component> lines = new ArrayList<>();
            lines.add(grey(r.id));
            MutableComponent kinds = Component.literal(kindsText(r.kinds)).withStyle(ChatFormatting.GOLD);
            if (r.by != null) kinds.append(grey(", ")).append(grey(ItemBanCommand.message("menu.by", r.by).getString()));
            lines.add(kinds);
            if (r.reason != null) lines.add(grey(r.reason));
            int max = Math.max(1, r.stack.getMaxStackSize());
            Screens.El card = Screens.item("i/" + index, r.stack).label(Component.literal(r.name)).lines(lines).set("card", true).width(CARD_WIDTH)
                    .tooltip(ItemBanCommand.message("menu.cardTip")).submit();
            List<Screens.El> row = new ArrayList<>();
            row.add(card);
            row.add(Screens.button("t/" + index + "/1", ItemBanCommand.message("menu.take")).style("primary").width(60).submit());
            if (max > 1) row.add(Screens.button("t/" + index + "/" + max, ItemBanCommand.message("menu.takeN", max)).width(68).submit());
            rows.add(Screens.row(row.toArray(new Screens.El[0])).set("align", "start"));
        }
        if (rows.isEmpty()) body.add(Screens.text(grey(ItemBanCommand.message("menu.empty").getString())).id("empty"));
        else body.add(Screens.list(Math.min(300, 20 + rows.size() * 46), rows.toArray(new Screens.El[0])).id("items"));
        body.add(Screens.text(grey(ItemBanCommand.message("menu.matches", hits.size(), v.rows.size(), page + 1, pages).getString())).id("count"));
        BanList list = ItemBans.current();
        return Screens.screen(SCREEN).title(ItemBanCommand.message("menu.title")).width(480)
                .subtitle(ItemBanCommand.message("menu.subtitle", list.size(), v.rows.size(),
                        ItemBanCommand.message(bypass ? "menu.on" : "menu.off").getString()))
                .body(body.toArray(new Screens.El[0]))
                .footer(Screens.button("prev", ItemBanCommand.message("menu.prev")).width(80).enabled(page > 0).submit(),
                        Screens.button("next", ItemBanCommand.message("menu.next")).width(80).enabled(page + 1 < pages).submit(),
                        Screens.button("close", ItemBanCommand.message("menu.close")).width(80).close())
                .build();
    }

    // ---- what a click does ------------------------------------------------------------------------------------------

    private static void handle(ScreenEvent ev) {
        ServerPlayer p = ev.player();
        if (ev.kind() == ScreenEvent.Kind.CLOSE) {
            if (ev.reason() != ScreenEvent.CloseReason.REPLACED) VIEWERS.remove(p.getUUID());
            return;
        }
        View v = VIEWERS.get(p.getUUID());
        if (v == null) return;
        if (!Permissions.has(p, Camafy.MODID, PERMISSION, 3)) {
            VIEWERS.remove(p.getUUID());
            ServerScreens.close(p);
            p.sendSystemMessage(ItemBanCommand.message("menu.refused").withStyle(ChatFormatting.RED));
            return;
        }
        if (ev.kind() == ScreenEvent.Kind.CHANGE) {
            if (ev.element().equals("search")) show(p, v.with(ev.values().text("search"), 0, null, true));
            return;
        }
        if (ev.kind() != ScreenEvent.Kind.SUBMIT) return;
        String el = ev.element();
        switch (el) {
            case "bypass" -> {
                boolean on = !BanBypass.applies(p);
                BanBypass.set(p, on);
                show(p, v.with(v.query, v.page, ItemBanCommand.message(on ? "bypass.on" : "bypass.off").getString(), true));
                return;
            }
            case "prev" -> {
                show(p, v.with(v.query, Math.max(0, v.page - 1), null, true));
                return;
            }
            case "next" -> {
                show(p, v.with(v.query, v.page + 1, null, true));
                return;
            }
            default -> {
            }
        }
        // t/<index>/<count> a Take button, i/<index> the item itself (one; a right click a stack)
        String[] parts = el.split("/");
        if (parts.length < 2 || !(parts[0].equals("t") || parts[0].equals("i"))) return;
        int index, count;
        try {
            index = Integer.parseInt(parts[1]);
            count = parts[0].equals("t") && parts.length > 2 ? Integer.parseInt(parts[2]) : -1;
        } catch (NumberFormatException e) {
            return;
        }
        if (v.revision != ItemBans.revision()) {
            // the list changed under the screen: drawn again from the list in force, nothing given
            show(p, new View(ItemBans.revision(), rows(ItemBans.current()), v.query, v.page, ItemBanCommand.message("menu.changed").getString(), false));
            return;
        }
        if (index < 0 || index >= v.rows.size()) return;
        Row r = v.rows.get(index);
        if (count < 0) count = ev.right() ? r.stack.getMaxStackSize() : 1;
        count = Math.max(1, Math.min(count, Math.max(1, r.stack.getMaxStackSize())));
        ItemStack stack = r.stack.copy();
        stack.setCount(count);
        boolean turnedOn = give(p, stack, "the menu");
        String status = ItemBanCommand.message("menu.gave", count, r.name).getString()
                + (turnedOn ? ItemBanCommand.message("bypass.suffix").getString() : "");
        show(p, v.with(v.query, v.page, status, true));
    }

    /**
     * Gives a staff member a banned stack: the bypass is turned on for them first (or the sweep would take it back),
     * the stack goes into the inventory or is dropped at their feet (as their own drop, which the bans leave alone),
     * and the log says who took what. True when the bypass was turned on by this.
     */
    public static boolean give(ServerPlayer p, ItemStack stack, String how) {
        boolean turnedOn = BanBypass.set(p, true);
        ItemStack copy = stack.copy();
        int count = copy.getCount();
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(copy.getItem());
        if (!p.getInventory().add(copy) && !copy.isEmpty()) {
            ItemEntity dropped = p.drop(copy, false, true);
            if (dropped != null) dropped.setNoPickUpDelay();
        }
        p.getInventory().setChanged();
        p.containerMenu.broadcastChanges();
        p.inventoryMenu.broadcastChanges();
        Camafy.LOGGER.info("[Camafy] item bans: {} took {} x {} ({}) through {}", p.getGameProfile().getName(), count, id,
                kindsText(ItemBans.current().kindsOf(stack)), how);
        return turnedOn;
    }

    /** Who has the menu open (the tests). */
    public static int viewers() {
        return VIEWERS.size();
    }

    /** The server stopped, or a player left. */
    static void forget(@Nullable UUID player) {
        if (player == null) VIEWERS.clear();
        else VIEWERS.remove(player);
    }
}
