package net.camacraft.camafy.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.camacraft.camafy.Camafy;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A screen shown as a chest menu, for a client without Camafy's channel: a screen of texts, buttons, items, heads and
 * layouts fits; inputs, sliders and tabs do not ({@link #fits}). Each element becomes an item: a button its icon (a
 * stone button without one) named by its label with its lines and tooltip as lore, a text a sheet of paper, an item
 * itself, a head the player's head. An element's {@code slot} puts it in that slot; the rest flow in order, nine to a
 * row, each {@code row} and {@code grid} row on a row of its own, the footer on the last row. Images, bars, spacers and
 * separators are left out. Nothing can be taken out.
 *
 * <p>A click runs the element's actions on the server: {@code submit} tells the host, {@code close} and {@code open}
 * do what they say, {@code command} runs as the player's own command source (their own permissions), {@code copy},
 * {@code url} and {@code suggest} become a chat line to click (the game asks before it opens a link), {@code sound}
 * plays to the player.
 */
final class ScreenChest {
    private ScreenChest() {}

    static boolean fits(ScreenDef.Screen screen) {
        for (ScreenDef.Element e : screen.elements.values()) {
            if (e.isInput() || e.type.equals("tabs") || e.type.equals("tab")) return false;
        }
        return true;
    }

    static boolean fits(ScreenDef def) {
        for (ScreenDef.Screen s : def.screens()) if (!fits(s)) return false;
        return true;
    }

    // ------------------------------------------------------------------ laying out

    private static final class Layout {
        final Map<Integer, ItemStack> items = new HashMap<>();
        final Map<Integer, String> slots = new HashMap<>();
        int row, col;

        void newRow() {
            if (col > 0) {
                row++;
                col = 0;
            }
        }

        void put(int slot, ItemStack stack, String id) {
            if (slot < 0 || slot >= 54 || items.containsKey(slot)) return;
            items.put(slot, stack);
            slots.put(slot, id);
        }

        void flow(ItemStack stack, String id) {
            while (row < 6 && items.containsKey(row * 9 + col)) advance();
            if (row >= 6) return;
            put(row * 9 + col, stack, id);
            advance();
        }

        void advance() {
            if (++col >= 9) {
                col = 0;
                row++;
            }
        }
    }

    private static Layout lay(ScreenDef.Screen screen) {
        Layout l = new Layout();
        // placed elements first, so the flow goes round them
        for (ScreenDef.Element e : screen.elements.values()) {
            int slot = (int) ScreenDef.num(e.json, "slot", -1);
            if (slot >= 0 && visibleUp(e)) {
                ItemStack stack = stack(e);
                if (stack != null) l.put(slot, stack, e.id);
            }
        }
        for (ScreenDef.Element e : screen.body) flow(l, e);
        if (!screen.footer.isEmpty()) {
            List<ScreenDef.Element> leaves = new ArrayList<>();
            for (ScreenDef.Element e : screen.footer) leaves(e, leaves);
            int last = Math.min(5, Math.max(l.col > 0 ? l.row + 1 : l.row, 1));
            int start = Math.max(0, (9 - leaves.size()) / 2);
            for (int i = 0; i < leaves.size() && start + i < 9; i++) {
                ItemStack stack = stack(leaves.get(i));
                if (stack != null) l.put(last * 9 + start + i, stack, leaves.get(i).id);
            }
        }
        return l;
    }

    private static boolean visibleUp(ScreenDef.Element e) {
        for (ScreenDef.Element p = e; p != null; p = p.parent) if (!p.visible()) return false;
        return true;
    }

    private static void leaves(ScreenDef.Element e, List<ScreenDef.Element> out) {
        if (!e.visible() || ScreenDef.num(e.json, "slot", -1) >= 0) return;
        if (ScreenDef.CONTAINERS.contains(e.type)) {
            for (ScreenDef.Element c : e.children) leaves(c, out);
        } else if (shows(e)) {
            out.add(e);
        }
    }

    private static boolean shows(ScreenDef.Element e) {
        return switch (e.type) {
            case "text", "button", "item", "head" -> true;
            default -> false;
        };
    }

    private static void flow(Layout l, ScreenDef.Element e) {
        if (!e.visible() || ScreenDef.num(e.json, "slot", -1) >= 0) return;
        switch (e.type) {
            case "row" -> {
                l.newRow();
                List<ScreenDef.Element> leaves = new ArrayList<>();
                for (ScreenDef.Element c : e.children) leaves(c, leaves);
                if (leaves.size() < 9) l.col = (9 - leaves.size()) / 2;
                for (ScreenDef.Element c : leaves) {
                    ItemStack stack = stack(c);
                    if (stack != null) l.flow(stack, c.id);
                }
                l.newRow();
            }
            case "grid" -> {
                l.newRow();
                int columns = (int) Math.max(1, Math.min(9, ScreenDef.num(e.json, "columns", 9)));
                int i = 0;
                List<ScreenDef.Element> leaves = new ArrayList<>();
                for (ScreenDef.Element c : e.children) leaves(c, leaves);
                for (ScreenDef.Element c : leaves) {
                    if (i > 0 && i % columns == 0) l.newRow();
                    ItemStack stack = stack(c);
                    if (stack != null) l.flow(stack, c.id);
                    i++;
                }
                l.newRow();
            }
            case "column", "panel", "list", "tabs", "tab" -> {
                for (ScreenDef.Element c : e.children) flow(l, c);
            }
            default -> {
                if (!shows(e)) return;
                ItemStack stack = stack(e);
                if (stack != null) l.flow(stack, e.id);
            }
        }
    }

    @Nullable
    private static Component component(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull()) return null;
        try {
            return Component.Serializer.fromJson(e);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static MutableComponent upright(Component c) {
        return Component.empty().withStyle(Style.EMPTY.withItalic(false).withColor(ChatFormatting.WHITE)).append(c);
    }

    @Nullable
    static ItemStack item(@Nullable JsonElement spec) {
        if (spec == null || !spec.isJsonObject()) return null;
        JsonObject o = spec.getAsJsonObject();
        ResourceLocation id = ResourceLocation.tryParse(ScreenDef.str(o, "id", ""));
        Item item = id == null ? null : ForgeRegistries.ITEMS.getValue(id);
        if (item == null || item == Items.AIR) return null;
        ItemStack stack = new ItemStack(item, (int) Math.max(1, Math.min(99, ScreenDef.num(o, "count", 1))));
        String nbt = ScreenDef.str(o, "nbt", "");
        if (!nbt.isEmpty()) {
            try {
                stack.setTag(TagParser.parseTag(nbt));
            } catch (Exception e) {
                // checked when the screen was read
            }
        }
        return stack;
    }

    @Nullable
    private static ItemStack stack(ScreenDef.Element e) {
        JsonObject o = e.json;
        ItemStack stack;
        Component name = null;
        List<Component> lore = new ArrayList<>();
        switch (e.type) {
            case "text" -> {
                stack = new ItemStack(Items.PAPER);
                name = component(o, "text");
            }
            case "button" -> {
                stack = item(o.get("icon"));
                if (stack == null) stack = new ItemStack(Items.STONE_BUTTON);
                name = component(o, "label");
            }
            case "item" -> {
                stack = item(o.get("item"));
                if (stack == null) return null;
                name = component(o, "label");
            }
            case "head" -> {
                stack = new ItemStack(Items.PLAYER_HEAD);
                String player = ScreenDef.str(o, "player", "");
                if (player.length() <= 16) stack.getOrCreateTag().putString("SkullOwner", player);
                name = component(o, "label");
                if (name == null) name = Component.literal(player);
            }
            default -> {
                return null;
            }
        }
        for (JsonElement line : ScreenDef.array(o, "lines")) {
            try {
                Component c = Component.Serializer.fromJson(line);
                if (c != null) lore.add(c);
            } catch (RuntimeException ignored) {
                // checked when the screen was read
            }
        }
        Component tooltip = component(o, "tooltip");
        if (tooltip != null) lore.add(tooltip);
        if (name != null && !name.getString().isEmpty()) stack.setHoverName(upright(name));
        if (!lore.isEmpty()) {
            ListTag list = new ListTag();
            for (Component line : lore) {
                MutableComponent l = Component.empty().withStyle(Style.EMPTY.withItalic(false).withColor(ChatFormatting.GRAY)).append(line);
                list.add(StringTag.valueOf(Component.Serializer.toJson(l)));
            }
            stack.getOrCreateTagElement("display").put("Lore", list);
        }
        if (!e.type.equals("item")) stack.getOrCreateTag().putInt("HideFlags", 127);
        return stack;
    }

    // ------------------------------------------------------------------ the menu

    static boolean open(ServerPlayer player, ScreenSession s) {
        ScreenDef.Screen screen = s.def.screen(s.current);
        if (screen == null) return false;
        Layout l = lay(screen);
        int used = 0;
        for (int slot : l.items.keySet()) used = Math.max(used, slot / 9 + 1);
        int rows = Math.max(1, Math.min(6, used));
        SimpleContainer container = new SimpleContainer(rows * 9);
        for (Map.Entry<Integer, ItemStack> e : l.items.entrySet()) if (e.getKey() < rows * 9) container.setItem(e.getKey(), e.getValue());
        s.slots.clear();
        s.slots.putAll(l.slots);
        Component title = component(screen.json, "title");
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new Menu(type(rows), id, inv, container, rows, s), title == null ? Component.literal(screen.id) : title));
        if (!(player.containerMenu instanceof Menu menu) || menu.session != s) return false;
        s.menu = menu;
        return true;
    }

    /** Fills the open chest again after an update (its title stays: the game can't change it while open). */
    static void refresh(ServerPlayer player, ScreenSession s) {
        if (!(s.menu instanceof Menu menu) || player.containerMenu != menu) return;
        ScreenDef.Screen screen = s.def.screen(s.current);
        if (screen == null) return;
        Layout l = lay(screen);
        s.slots.clear();
        s.slots.putAll(l.slots);
        for (int i = 0; i < menu.getContainer().getContainerSize(); i++) menu.getContainer().setItem(i, l.items.getOrDefault(i, ItemStack.EMPTY));
        menu.broadcastChanges();
    }

    private static MenuType<?> type(int rows) {
        return switch (rows) {
            case 1 -> MenuType.GENERIC_9x1;
            case 2 -> MenuType.GENERIC_9x2;
            case 3 -> MenuType.GENERIC_9x3;
            case 4 -> MenuType.GENERIC_9x4;
            case 5 -> MenuType.GENERIC_9x5;
            default -> MenuType.GENERIC_9x6;
        };
    }

    /** A click on an element's item: its actions, on the server. */
    private static void click(ServerPlayer player, ScreenSession s, String elementId, boolean right, boolean shift) {
        ScreenDef.Screen screen = s.def.screen(s.current);
        ScreenDef.Element el = screen == null ? null : screen.element(elementId);
        if (el == null || !el.usable()) return;
        boolean close = false;
        String open = null;
        for (JsonElement ae : el.actions()) {
            if (!ae.isJsonObject()) continue;
            JsonObject a = ae.getAsJsonObject();
            switch (ScreenDef.str(a, "type", "")) {
                case "submit" -> {
                    ServerScreens.chestSubmit(player, s, el.id, right, shift);
                    if (ScreenDef.bool(a, "close", false)) close = true;
                }
                case "close" -> close = true;
                case "open" -> open = ScreenDef.str(a, "screen", "");
                case "command" -> {
                    String command = template(ScreenDef.str(a, "command", ""), s);
                    // the player's own source: their permission level, their permission nodes, nothing more
                    player.server.getCommands().performPrefixedCommand(player.createCommandSourceStack(), command);
                }
                case "suggest" -> chat(player, "Click to write: " + ScreenDef.str(a, "command", ""),
                        new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/" + strip(ScreenDef.str(a, "command", ""))));
                case "copy" -> chat(player, "Click to copy: " + ScreenDef.str(a, "text", ""),
                        new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, ScreenDef.str(a, "text", "")));
                case "url" -> chat(player, "Click to open: " + ScreenDef.str(a, "url", ""),
                        new ClickEvent(ClickEvent.Action.OPEN_URL, ScreenDef.str(a, "url", "")));
                case "sound" -> {
                    ResourceLocation id = ResourceLocation.tryParse(ScreenDef.str(a, "sound", ""));
                    if (id != null) {
                        SoundEvent sound = ForgeRegistries.SOUND_EVENTS.getValue(id);
                        player.playNotifySound(sound != null ? sound : SoundEvent.createVariableRangeEvent(id), SoundSource.MASTER,
                                (float) ScreenDef.num(a, "volume", 1), (float) ScreenDef.num(a, "pitch", 1));
                    }
                }
                default -> {
                }
            }
            if (s.ended || ServerScreens.session(player) != s) return;   // a handler or a command closed or replaced it
        }
        if (open != null && s.def.screen(open) != null) {
            s.current = open;
            s.switching = true;
            try {
                open(player, s);
            } finally {
                s.switching = false;
            }
            ServerScreens.chestNavigated(player, s);
            return;
        }
        if (close) ServerScreens.close(player, s);
    }

    private static String strip(String command) {
        return command.startsWith("/") ? command.substring(1) : command;
    }

    /** A command with {@code $(id)} filled in from the screen's values (as a 1.21.6 dialog's template). */
    static String template(String command, ScreenSession s) {
        String out = strip(command);
        ScreenValues values = s.values();
        for (String id : values.ids()) out = out.replace("$(" + id + ")", values.text(id).replace("\n", " "));
        return out;
    }

    private static void chat(ServerPlayer player, String text, ClickEvent click) {
        player.sendSystemMessage(Component.literal(text).withStyle(Style.EMPTY.withColor(ChatFormatting.AQUA).withUnderlined(true)
                .withClickEvent(click).withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("Click")))));
    }

    static final class Menu extends ChestMenu {
        final ScreenSession session;
        private final int rows;
        private long lastClick;

        Menu(MenuType<?> type, int id, Inventory inventory, SimpleContainer container, int rows, ScreenSession session) {
            super(type, id, inventory, container, rows);
            this.rows = rows;
            this.session = session;
        }

        @Override
        public void clicked(int slotId, int button, ClickType clickType, Player player) {
            if (player instanceof ServerPlayer sp) {
                if (slotId >= 0 && slotId < rows * 9 && (clickType == ClickType.PICKUP || clickType == ClickType.QUICK_MOVE)) {
                    long now = System.currentTimeMillis();
                    String id = session.slots.get(slotId);
                    if (id != null && now - lastClick >= 50) {
                        lastClick = now;
                        try {
                            click(sp, session, id, button == 1, clickType == ClickType.QUICK_MOVE);
                        } catch (RuntimeException e) {
                            Camafy.LOGGER.error("[Camafy] a click in the chest menu of screen \"{}\" failed", session.def.id(), e);
                        }
                    }
                }
                if (sp.containerMenu == this) sendAllDataToRemote();   // undo what the client predicted
            }
        }

        @Override
        public ItemStack quickMoveStack(Player player, int index) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean canTakeItemForPickAll(ItemStack stack, net.minecraft.world.inventory.Slot slot) {
            return false;
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }

        @Override
        public void removed(Player player) {
            super.removed(player);
            if (player instanceof ServerPlayer sp) ServerScreens.closedChest(sp, session);
        }
    }

    /** Lore lines of an item, for hosts that turn chest items into screen elements. */
    static JsonArray loreOf(ItemStack stack) {
        JsonArray out = new JsonArray();
        CompoundTag display = stack.getTagElement("display");
        if (display == null) return out;
        ListTag lore = display.getList("Lore", 8);
        for (int i = 0; i < lore.size(); i++) {
            try {
                Component line = Component.Serializer.fromJson(lore.getString(i));
                if (line != null) out.add(Component.Serializer.toJsonTree(line));
            } catch (RuntimeException ignored) {
                // a lore line that is no text component is left out
            }
        }
        return out;
    }
}
