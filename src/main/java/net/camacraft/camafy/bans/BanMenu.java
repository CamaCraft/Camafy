package net.camacraft.camafy.bans;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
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
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@code /itemban menu} (0.1.114): every banned item on a staff member's screen (a Camafy server screen in the
 * dashboard look), with its icon, name, id, kinds, group, who banned it and why, a search box that narrows the list as
 * it is typed, a group filter (0.1.141), pages of {@link #PAGE}, and a Take button per item (one, or a stack; a click on
 * the item itself takes one, a right click a stack). Taking turns the bans off for that player ({@link BanBypass}: the
 * inventory sweep would take the item back within a second otherwise), which a button on the screen also switches. The
 * server resolves the banned items itself from the registry (an entry's wildcard or tag becomes every item it covers,
 * an NBT entry the stack with that tag), keeps each viewer's list, and reads a click as a slot of the page it last
 * showed that viewer, never as an item id from the client; the permission is asked again for every click.
 *
 * <p>Since 0.1.141 the screen is sent once: a page is {@link #PAGE} fixed slots ({@code r/<slot>}: the card
 * {@code i/<slot>} and its buttons {@code t/<slot>/1}, {@code t/<slot>/n}), and a search, a group or a page changes the
 * slots with one update of the open screen ({@link ServerScreens#update}) instead of sending the whole screen again,
 * so the search box is never built anew under the typing (before, every pause in the typing sent the screen again,
 * 40 cards and all, and the client built every widget again). The box tells the server after
 * {@link #PAUSE_MS} of rest. A click made on a page the server has changed since is dropped as stale (the slots'
 * {@code enabled} moves with every update).</p>
 *
 * @since 0.1.114
 */
public final class BanMenu {
    public static final String SCREEN = "camafy_itemban_menu";
    /** Items shown per page. */
    public static final int PAGE = 40;
    /** The permission that opens the menu, takes items and bypasses the bans ({@code camafy.command.itemban.take}, operator level 3). */
    public static final String PERMISSION = "command.itemban.take";
    /** How long the search box rests before the server hears it (0.1.141; it was 400). */
    public static final int PAUSE_MS = 150;
    /** The group filter's option for every group. */
    public static final String ALL_GROUPS = BanGroup.ALL;
    private static final int CARD_WIDTH = 300;

    /** One banned item as the menu shows it; {@code haystack} is what a search matches against, lower case. */
    public record Row(ItemStack stack, String id, String name, Set<BanKind> kinds, @Nullable String reason, @Nullable String by, String group, String haystack) {
        public boolean matches(String[] words) {
            for (String w : words) if (!haystack.contains(w)) return false;
            return true;
        }
    }

    /**
     * What a viewer sees: the rows of the list revision the screen was built from, the search, the group, the page,
     * and which row each slot of the page shows (-1: none).
     */
    private record View(int revision, List<Row> rows, String query, String group, int page, int[] slots) {
        View with(String q, String g, int p) {
            return new View(revision, rows, q, g, p, slots);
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
        String group = entry == null ? BanGroup.OTHER : list.groupOf(entry);
        BanGroup g = list.group(group);
        String groupName = g == null ? group : g.displayName();
        String hay = (name + " " + id + " " + kindsText(kinds) + " " + (reason == null ? "" : reason) + " " + (by == null ? "" : by)
                + " " + group + " " + groupName).toLowerCase(Locale.ROOT);
        return new Row(stack, id, name, kinds, reason, by, group, hay);
    }

    /** {@code all}, or the kinds' keys with spaces after the commas. */
    public static String kindsText(Set<BanKind> kinds) {
        return BanKind.describe(kinds).replace(",", ", ");
    }

    /** The rows a search keeps: every word of the query somewhere in the row's name, id, kinds, reason, who or group. */
    public static List<Row> filter(List<Row> rows, String query) {
        return filter(rows, query, ALL_GROUPS);
    }

    /** The rows a search keeps within one group ({@link #ALL_GROUPS}: every group). */
    public static List<Row> filter(List<Row> rows, String query, String group) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        boolean anyGroup = group == null || group.isEmpty() || group.equals(ALL_GROUPS);
        if (q.isEmpty() && anyGroup) return rows;
        String[] words = q.isEmpty() ? new String[0] : q.split("\\s+");
        List<Row> out = new ArrayList<>();
        for (Row r : rows) if ((anyGroup || r.group.equals(group)) && r.matches(words)) out.add(r);
        return out;
    }

    // ---- opening and drawing ----------------------------------------------------------------------------------------

    /** Opens the menu for a player who has the permission (checked by the command). */
    public static boolean open(ServerPlayer p) {
        BanList list = ItemBans.current();
        View v = new View(ItemBans.revision(), rows(list), "", ALL_GROUPS, 0, new int[PAGE]);
        return show(p, v, ItemBans.enabled() ? null : ItemBanCommand.message("disabled").getString(), false);
    }

    private static boolean show(ServerPlayer p, View v, @Nullable String status, boolean ok) {
        View placed = place(v);
        VIEWERS.put(p.getUUID(), placed);
        ServerScreens.Shown shown = ServerScreens.open(p, build(p, placed, status, ok), BanMenu::handle, false);
        if (shown == ServerScreens.Shown.NONE) {
            VIEWERS.remove(p.getUUID());
            p.sendSystemMessage(ItemBanCommand.message("menu.noScreen").withStyle(ChatFormatting.RED));
            return false;
        }
        return true;
    }

    /** The view with its page held to the pages there are and the rows of that page in its slots. */
    private static View place(View v) {
        List<Row> hits = filter(v.rows, v.query, v.group);
        int pages = Math.max(1, (hits.size() + PAGE - 1) / PAGE);
        int page = Math.max(0, Math.min(v.page, pages - 1));
        int[] slots = new int[PAGE];
        Arrays.fill(slots, -1);
        Map<Row, Integer> index = indexOf(v.rows);
        for (int s = 0; s < PAGE; s++) {
            int i = page * PAGE + s;
            if (i < hits.size()) slots[s] = index.get(hits.get(i));
        }
        return new View(v.revision, v.rows, v.query, v.group, page, slots);
    }

    /** Each row's index in the full list (rows compare by identity: each is one object of the cached list). */
    private static Map<Row, Integer> indexOf(List<Row> rows) {
        Map<Row, Integer> out = new java.util.IdentityHashMap<>();
        for (int i = 0; i < rows.size(); i++) out.put(rows.get(i), i);
        return out;
    }

    private static MutableComponent grey(String s) {
        return Component.literal(s).withStyle(ChatFormatting.GRAY);
    }

    private static List<Component> cardLines(Row r) {
        List<Component> lines = new ArrayList<>();
        lines.add(grey(r.id));
        MutableComponent kinds = Component.literal(kindsText(r.kinds)).withStyle(ChatFormatting.GOLD);
        kinds.append(grey(" · " + r.group));
        if (r.by != null && !r.by.equals(r.group)) kinds.append(grey(", ")).append(grey(ItemBanCommand.message("menu.by", r.by).getString()));
        lines.add(kinds);
        if (r.reason != null) lines.add(grey(r.reason));
        return lines;
    }

    private static Component countLine(View v) {
        int hits = filter(v.rows, v.query, v.group).size();
        int pages = Math.max(1, (hits + PAGE - 1) / PAGE);
        return grey(ItemBanCommand.message("menu.matches", hits, v.rows.size(), v.page + 1, pages).getString());
    }

    private static int pages(View v) {
        int hits = filter(v.rows, v.query, v.group).size();
        return Math.max(1, (hits + PAGE - 1) / PAGE);
    }

    static ScreenDef build(ServerPlayer p, View v, @Nullable String status, boolean ok) {
        boolean bypass = BanBypass.applies(p);
        BanList list = ItemBans.current();
        List<Screens.El> body = new ArrayList<>();
        // the group filter: every group with its number of items, in the list's order (0.1.141)
        Map<String, Integer> perGroup = new LinkedHashMap<>();
        for (String g : list.groupIds()) perGroup.put(g, 0);
        for (Row r : v.rows) perGroup.merge(r.group, 1, Integer::sum);
        Screens.El groups = Screens.choice("group", ItemBanCommand.message("menu.group"))
                .tooltip(ItemBanCommand.message("menu.groupTip")).width(150);
        groups.option(ALL_GROUPS, ItemBanCommand.message("menu.groupAll", v.rows.size()));
        int options = 1;
        for (Map.Entry<String, Integer> g : perGroup.entrySet()) {
            if (g.getValue() == 0 || options >= 63) continue;
            BanGroup group = list.group(g.getKey());
            groups.option(g.getKey(), Component.literal((group == null ? g.getKey() : group.displayName()) + " (" + g.getValue() + ")"));
            options++;
        }
        groups.value(v.group).submitOnChange();
        body.add(Screens.row(
                Screens.input("search", 64, PAUSE_MS).set("hint", ItemBanCommand.message("menu.search")).value(v.query).width(CARD_WIDTH - 156).submitOnChange(),
                groups,
                Screens.button("bypass", ItemBanCommand.message(bypass ? "menu.bypass.on" : "menu.bypass.off")).style(bypass ? "primary" : "normal")
                        .tooltip(ItemBanCommand.message("menu.bypassTip")).width(136).submit()
        ).set("align", "start"));
        body.add(Screens.text(status == null ? Component.literal(" ") : Component.literal(status).withStyle(ok ? ChatFormatting.GREEN : ChatFormatting.RED))
                .id("status").visible(status != null && !status.isEmpty()));
        List<Screens.El> rows = new ArrayList<>();
        for (int s = 0; s < PAGE; s++) {
            Row r = v.slots[s] >= 0 ? v.rows.get(v.slots[s]) : null;
            ItemStack stack = r == null ? new ItemStack(Items.BARRIER) : r.stack;
            int max = Math.max(1, stack.getMaxStackSize());
            Screens.El card = Screens.item("i/" + s, stack).label(Component.literal(r == null ? "-" : r.name))
                    .lines(r == null ? List.of(Component.literal(" ")) : cardLines(r)).set("card", true).width(CARD_WIDTH)
                    .tooltip(ItemBanCommand.message("menu.cardTip")).submit();
            rows.add(Screens.row(card,
                    Screens.button("t/" + s + "/1", ItemBanCommand.message("menu.take")).style("primary").width(60).submit(),
                    Screens.button("t/" + s + "/n", ItemBanCommand.message("menu.takeN", max)).width(68).visible(max > 1).submit()
            ).id("r/" + s).set("align", "start").visible(r != null));
        }
        body.add(Screens.text(grey(ItemBanCommand.message("menu.empty").getString())).id("empty").visible(v.slots[0] < 0));
        body.add(Screens.list(300, rows.toArray(new Screens.El[0])).id("items"));
        body.add(Screens.text(countLine(v)).id("count"));
        int pages = pages(v);
        return Screens.screen(SCREEN).title(ItemBanCommand.message("menu.title")).width(480)
                .subtitle(subtitle(list, v, bypass))
                .body(body.toArray(new Screens.El[0]))
                .footer(Screens.button("prev", ItemBanCommand.message("menu.prev")).width(80).enabled(v.page > 0).submit(),
                        Screens.button("next", ItemBanCommand.message("menu.next")).width(80).enabled(v.page + 1 < pages).submit(),
                        Screens.button("close", ItemBanCommand.message("menu.close")).width(80).close())
                .build();
    }

    private static Component subtitle(BanList list, View v, boolean bypass) {
        return ItemBanCommand.message("menu.subtitle", list.size(), v.rows.size(), ItemBanCommand.message(bypass ? "menu.on" : "menu.off").getString());
    }

    /**
     * Shows another page, search or group by changing the open screen's slots (one update); the whole screen again
     * only when the update can't be sent.
     */
    private static void refresh(ServerPlayer p, View v) {
        View placed = place(v);
        VIEWERS.put(p.getUUID(), placed);
        JsonArray changes = new JsonArray();
        for (int s = 0; s < PAGE; s++) {
            int i = placed.slots[s];
            JsonObject row = change("r/" + s);
            row.addProperty("visible", i >= 0);
            changes.add(row);
            if (i < 0) continue;
            Row r = placed.rows.get(i);
            int max = Math.max(1, r.stack.getMaxStackSize());
            JsonObject card = change("i/" + s);
            card.add("item", Screens.itemSpec(r.stack));
            card.add("label", Component.Serializer.toJsonTree(Component.literal(r.name)));
            JsonArray lines = new JsonArray();
            for (Component c : cardLines(r)) lines.add(Component.Serializer.toJsonTree(c));
            card.add("lines", lines);
            // "enabled" is a limit: a click the client made on the page before this one is stale and dropped
            card.addProperty("enabled", true);
            changes.add(card);
            JsonObject one = change("t/" + s + "/1");
            one.addProperty("enabled", true);
            changes.add(one);
            JsonObject many = change("t/" + s + "/n");
            many.add("label", Component.Serializer.toJsonTree(ItemBanCommand.message("menu.takeN", max)));
            many.addProperty("visible", max > 1);
            many.addProperty("enabled", true);
            changes.add(many);
        }
        JsonObject empty = change("empty");
        empty.addProperty("visible", placed.slots[0] < 0);
        changes.add(empty);
        JsonObject count = change("count");
        count.add("text", Component.Serializer.toJsonTree(countLine(placed)));
        changes.add(count);
        int pages = pages(placed);
        JsonObject prev = change("prev");
        prev.addProperty("enabled", placed.page > 0);
        changes.add(prev);
        JsonObject next = change("next");
        next.addProperty("enabled", placed.page + 1 < pages);
        changes.add(next);
        if (!ServerScreens.update(p, changes)) show(p, placed, null, true);
    }

    private static JsonObject change(String id) {
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        return o;
    }

    /** The status line, the bypass button and the subtitle (after a take or a switch of the bypass). */
    private static void status(ServerPlayer p, View v, String status, boolean ok) {
        boolean bypass = BanBypass.applies(p);
        JsonArray changes = new JsonArray();
        JsonObject line = change("status");
        line.add("text", Component.Serializer.toJsonTree(Component.literal(status).withStyle(ok ? ChatFormatting.GREEN : ChatFormatting.RED)));
        line.addProperty("visible", true);
        changes.add(line);
        JsonObject button = change("bypass");
        button.add("label", Component.Serializer.toJsonTree(ItemBanCommand.message(bypass ? "menu.bypass.on" : "menu.bypass.off")));
        button.addProperty("style", bypass ? "primary" : "normal");
        changes.add(button);
        JsonObject head = new JsonObject();
        head.add("subtitle", Component.Serializer.toJsonTree(subtitle(ItemBans.current(), v, bypass)));
        changes.add(head);
        if (!ServerScreens.update(p, changes)) show(p, v, status, ok);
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
        if (v.revision != ItemBans.revision()) {
            // the list changed under the screen: drawn again from the list in force, nothing given
            show(p, new View(ItemBans.revision(), rows(ItemBans.current()), v.query, v.group, v.page, new int[PAGE]),
                    ItemBanCommand.message("menu.changed").getString(), false);
            return;
        }
        if (ev.kind() == ScreenEvent.Kind.CHANGE) {
            if (ev.element().equals("search")) refresh(p, v.with(ev.values().text("search"), v.group, 0));
            else if (ev.element().equals("group")) refresh(p, v.with(v.query, groupOf(ev.values().option("group")), 0));
            return;
        }
        if (ev.kind() != ScreenEvent.Kind.SUBMIT) return;
        String el = ev.element();
        switch (el) {
            case "bypass" -> {
                boolean on = !BanBypass.applies(p);
                BanBypass.set(p, on);
                status(p, v, ItemBanCommand.message(on ? "bypass.on" : "bypass.off").getString(), true);
                return;
            }
            case "prev" -> {
                refresh(p, v.with(v.query, v.group, Math.max(0, v.page - 1)));
                return;
            }
            case "next" -> {
                refresh(p, v.with(v.query, v.group, v.page + 1));
                return;
            }
            default -> {
            }
        }
        // t/<slot>/1 or t/<slot>/n a Take button, i/<slot> the item itself (one; a right click a stack)
        String[] parts = el.split("/");
        if (parts.length < 2 || !(parts[0].equals("t") || parts[0].equals("i"))) return;
        int slot;
        try {
            slot = Integer.parseInt(parts[1]);
        } catch (NumberFormatException e) {
            return;
        }
        if (slot < 0 || slot >= PAGE || v.slots[slot] < 0 || v.slots[slot] >= v.rows.size()) return;
        Row r = v.rows.get(v.slots[slot]);
        int max = Math.max(1, r.stack.getMaxStackSize());
        int count;
        if (parts[0].equals("t")) count = parts.length > 2 && parts[2].equals("1") ? 1 : max;
        else count = ev.right() ? max : 1;
        count = Math.max(1, Math.min(count, max));
        ItemStack stack = r.stack.copy();
        stack.setCount(count);
        boolean turnedOn = give(p, stack, "the menu");
        String text = ItemBanCommand.message("menu.gave", count, r.name).getString()
                + (turnedOn ? ItemBanCommand.message("bypass.suffix").getString() : "");
        status(p, v, text, true);
    }

    /** The group filter's choice as a group id ({@link #ALL_GROUPS} for anything else). */
    private static String groupOf(@Nullable String option) {
        if (option == null || option.isEmpty()) return ALL_GROUPS;
        String g = BanGroup.sanitize(option);
        return g == null ? ALL_GROUPS : g;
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
