package net.camacraft.camafy.client.chattabs;

import net.camacraft.camafy.chat.ChatTabs;
import net.camacraft.camafy.client.chat.ChatView;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.ChatFormatting;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.GuiMessageTag;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraftforge.client.event.ClientChatEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * The chat with a history per channel (0.1.152, patch {@code chat_tabs}): on a server that names its players' channels
 * ({@link ChatTabs}: CamaCraft Social's servers), the chat shows only the lines of the channel picked, the others keep
 * collecting what arrives meanwhile, and the open chat shows the channels as a row of tabs above its input box (a
 * click picks one, the server's {@code /ch <channel>} too; a number counts the lines a tab got while not shown). Lines
 * of no channel (system lines, command answers, whispers, deaths and joins, announcements, a match's chat) go into
 * every tab. A tab the player may only read shows its lines; a plain line typed there is not sent (they are told).
 *
 * <p>Each tab is a list of the chat's own messages: the chat's message list is pointed at the tab shown
 * ({@code ChatComponentTabsMixin}), a line for another tab is added by the game's own code into that tab's list while
 * the drawn lines go nowhere, and switching re-wraps the tab's messages as a resized chat does, so Chat Heads, Quark's
 * item icons, Modern UI's text and the client's text filter see the game's own path. Each tab keeps the chat's limit
 * ({@code [chat] historyLines}). Nothing is kept on disk; leaving the server, or a server that names no channels, gives
 * one history again.</p>
 *
 * <p>Across a switch between two servers of one network (0.1.153; CamaCraft Networking's hop, which leaves the first
 * server as a disconnect does) every tab is carried: the hop takes the tabs before it leaves ({@link #keep}) and hands
 * them back on arrival ({@link #restore}) with the line that marks the seam. Each tab the next server names gets its
 * lines back below what that server sent and the seam, with its unread count; the tab that was shown is shown again
 * (and asked of the server as a click asks it). A tab the next server doesn't name is not shown and its lines go
 * nowhere else: they are parked, and come back with the tab should a server name it later in the session. The next
 * server's tab list may come before or after the hand-back; both orders end the same. A real disconnect drops all of
 * it. {@code -Dcamafy.chatTabsCarry=false}: nothing is carried (the hop keeps the lines of the tab shown, as before).</p>
 */
public final class ChatTabsClient {
    public static final String PATCH = "chat_tabs";
    private static final int PENDING_MAX = 256;

    private record Tab(String id, Component label, int colour, boolean canSend) {}

    private record Box(String id, int x0, int y0, int x1, int y1) {}

    private static boolean on;
    private static List<Tab> tabs = List.of();
    /** The tab the server sends this player's plain chat to. */
    private static String active = "talk";
    /** The tab shown. */
    private static String viewed = "talk";
    private static final Map<String, List<GuiMessage>> LISTS = new HashMap<>();
    /** The lines of no channel, for a tab that opens later. */
    private static final List<GuiMessage> COMMON = new ArrayList<>();
    private static final Map<String, Integer> UNREAD = new HashMap<>();
    private static final Map<Long, String> PENDING = new LinkedHashMap<>(64, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, String> eldest) {
            return size() > PENDING_MAX;
        }
    };
    /** The tab of the next chat message handed on (set as a chat packet is handled, taken when its line is queued). */
    @Nullable
    private static String armed;
    /** The tab of the line being added now (null: every tab). */
    @Nullable
    private static String current;
    private static List<Box> boxes = List.of();
    private static int linesFiled;
    private static int tagsReceived;
    /** At most this many tabs wait parked (a State names sixteen at most). */
    private static final int PARKED_MAX = 16;

    /** A tab's lines and unread count, carried over a switch and not shown: no server has named the tab since. */
    private record Parked(List<GuiMessage> lines, int unread) {}

    /** The tabs carried over the last switch that no tab list has named since, by id (0.1.153). */
    private static final Map<String, Parked> PARKED = new LinkedHashMap<>();
    /** The seam line of the last switch: what lies below it in a list came with the switch. */
    @Nullable
    private static GuiMessage parkedSeam;
    /** What a switch handed back before the arrival's tab list came (the chat is one history meanwhile), or null. */
    @Nullable
    private static Kept arriving;
    private static int carriesRestored;

    private ChatTabsClient() {}

    public static boolean patchOn() {
        return Patches.isOn(PATCH) && !"false".equals(System.getProperty("camafy.chatTabs"));
    }

    /** Called once from the client's start. */
    public static void init(IEventBus forge) {
        if (!patchOn()) return;
        forge.addListener((ScreenEvent.Render.Pre e) -> {
            if (rowShown() && e.getScreen() instanceof ChatScreen) render(e.getGuiGraphics(), e.getScreen().height, e.getMouseX(), e.getMouseY());
        });
        // after the screen: a click its suggestion list or input box took never reaches the tabs
        forge.addListener((ScreenEvent.MouseButtonPressed.Post e) -> {
            if (rowShown() && !e.wasHandled() && e.getButton() == 0 && e.getScreen() instanceof ChatScreen) click(e.getMouseX(), e.getMouseY());
        });
        forge.addListener(EventPriority.LOW, (ClientChatEvent e) -> {
            if (!on || e.getMessage().startsWith("/")) return;
            Tab t = tab(viewed);
            if (t == null || t.canSend() || viewed.equals(active)) return;
            e.setCanceled(true);
            Minecraft.getInstance().gui.getChat().addMessage(Component.translatableWithFallback("camafy.chat.read_only",
                    "You can only read %s: pick another tab to talk.", t.label()).withStyle(ChatFormatting.RED));
        });
        forge.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> reset());
    }

    /** Whether the chat keeps a history per channel now. */
    public static boolean active() {
        return on;
    }

    /**
     * Whether the row of tabs is drawn: only while there is something to switch between. A player whose only channel
     * is talk (no other channel's read permission, no party, no faction) sees the chat as it always was.
     */
    public static boolean rowShown() {
        return on && tabs.size() > 1;
    }

    /** The tab shown (for the pack harness). */
    public static String viewed() {
        return viewed;
    }

    /** The tab the server sends this player's lines to (for the pack harness). */
    public static String talksOn() {
        return active;
    }

    /** The tabs' ids, in their order (for the pack harness). */
    public static List<String> tabIds() {
        List<String> out = new ArrayList<>();
        for (Tab t : tabs) out.add(t.id());
        return out;
    }

    /** The lines a tab holds, newest first, as text (for the pack harness). */
    public static List<String> linesOf(String id) {
        List<String> out = new ArrayList<>();
        List<GuiMessage> l = LISTS.get(id);
        if (l != null) for (GuiMessage m : l) out.add(m.content().getString());
        return out;
    }

    /** Whether the player may talk in the tab {@code id}, or null for a tab they don't have (for the pack harness). */
    @Nullable
    public static Boolean canSend(String id) {
        Tab t = tab(id);
        return t == null ? null : t.canSend();
    }

    /** Lines a tab got while not shown. */
    public static int unread(String id) {
        return UNREAD.getOrDefault(id, 0);
    }

    /** Where a tab was last drawn on the open chat, {x0, y0, x1, y1} in GUI pixels, or null (for the pack harness). */
    @Nullable
    public static int[] tabBox(String id) {
        for (Box b : boxes) if (b.id().equals(id)) return new int[]{b.x0(), b.y0(), b.x1(), b.y1()};
        return null;
    }

    /** How many lines went into a tab not shown (for the pack harness). */
    public static int linesFiled() {
        return linesFiled;
    }

    // ---- the server's word --------------------------------------------------------------------------------------------

    public static void onState(String newActive, List<ChatTabs.TabInfo> infos) {
        if (!patchOn()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui == null) return;
        ChatComponent chat = mc.gui.getChat();
        if (infos.isEmpty()) {
            disable(chat);
            return;
        }
        List<Tab> next = new ArrayList<>(infos.size());
        Set<String> ids = new LinkedHashSet<>();
        for (ChatTabs.TabInfo i : infos) {
            if (!ids.add(i.id())) continue;
            next.add(new Tab(i.id(), i.label(), i.colour(), i.canSend()));
        }
        String newActiveTab = ids.contains(newActive) ? newActive : next.get(0).id();
        if (!on) {
            List<GuiMessage> base = new ArrayList<>(((ChatTabsHolder) chat).camafy$allMessages());
            // after a switch handed back before this list came: the one history is what this server sent, the seam, and
            // the tab that stood for the chat; the lines of no channel are what lies above the seam and the carried ones
            Kept came = arriving;
            arriving = null;
            COMMON.clear();
            COMMON.addAll(came == null ? base : belowSeam(base, came.common));
            LISTS.clear();
            UNREAD.clear();
            for (Tab t : next) LISTS.put(t.id(), fresh(t.id()));
            tabs = next;
            active = newActiveTab;
            on = true;
            // the tab shown before the switch, where this server names it too (never a parked one: a party or faction
            // tab this server doesn't have falls back to the channel talked on here, and nothing is asked or said)
            boolean carried = came != null && came.viewed != null && ids.contains(came.viewed);
            String want = carried ? came.viewed : newActiveTab;
            show(chat, want);
            if (carried) ask(want);
            return;
        }
        for (Tab t : next) LISTS.computeIfAbsent(t.id(), ChatTabsClient::fresh);
        LISTS.keySet().removeIf(k -> !ids.contains(k));
        UNREAD.keySet().removeIf(k -> !ids.contains(k));
        tabs = next;
        String before = active;
        active = newActiveTab;
        if (!LISTS.containsKey(viewed) || !before.equals(active)) show(chat, active);
    }

    public static void onTag(byte kind, long key, String tab) {
        if (!patchOn()) return;
        tagsReceived++;
        PENDING.put(mix(kind, key), tab);
    }

    /** How many channel marks this client got (for the pack harness). */
    public static int tagsReceived() {
        return tagsReceived;
    }

    private static long mix(byte kind, long key) {
        return key ^ ((long) kind << 61);
    }

    // ---- the chat's hooks ---------------------------------------------------------------------------------------------

    /** A player chat packet is being handled: the tab its line belongs to, if the server marked it. */
    public static void armPlayer(PlayerChatMessage message) {
        armed = on && message != null ? PENDING.remove(mix(ChatTabs.KIND_PLAYER, ChatTabs.playerKey(message))) : null;
    }

    /** A relayed (disguised) chat packet is being handled. */
    public static void armDisguised(Component content) {
        armed = on ? PENDING.remove(mix(ChatTabs.KIND_DISGUISED, ChatTabs.disguisedKey(content))) : null;
    }

    /** The chat listener queues (or runs) a message's handler: it adds its line under the armed tab, now or later. */
    public static BooleanSupplier wrap(BooleanSupplier handler) {
        String tab = armed;
        armed = null;
        if (tab == null || handler == null) return handler;
        return () -> {
            String before = current;
            current = tab;
            try {
                return handler.getAsBoolean();
            } finally {
                current = before;
            }
        };
    }

    /** Quark's shared item from {@code sender} is being added to the chat. */
    public static void beginShare(UUID sender) {
        current = on && sender != null ? PENDING.remove(mix(ChatTabs.KIND_SHARE, ChatTabs.shareKey(sender))) : null;
    }

    public static void endShare() {
        current = null;
    }

    /**
     * The list a line being added belongs in when that is not the tab shown (the mixin adds it there), or null: shown
     * here (its tab is the one shown, it has none, or a tab this client doesn't know yet, which shows everywhere).
     */
    @Nullable
    public static List<GuiMessage> hiddenListFor() {
        if (!on || current == null || current.equals(viewed)) return null;
        // a channel the server's next tab list will name (a read permission just given): its lines wait in a list of
        // their own, not shown, until the tab comes (or go with it when the list doesn't name it)
        return LISTS.computeIfAbsent(current, ChatTabsClient::fresh);
    }

    /** A line went into a tab not shown. */
    public static void filedHidden() {
        if (current != null) {
            UNREAD.merge(current, 1, Integer::sum);
            linesFiled++;
        }
    }

    /** A line was added to the tab shown; one of no channel goes into every other tab too. */
    public static void addedShown(@Nullable GuiMessage message) {
        if (!on || message == null) return;
        if (current != null) return;
        int max = ChatView.historyLines();
        List<GuiMessage> shown = LISTS.get(viewed);
        for (List<GuiMessage> l : LISTS.values()) {
            if (l == shown) continue;
            l.add(0, message);
            while (l.size() > max) l.remove(l.size() - 1);
        }
        COMMON.add(0, message);
        while (COMMON.size() > max) COMMON.remove(COMMON.size() - 1);
    }

    /** The chat was emptied (a server's {@code /chat clear}): every tab is. */
    public static void cleared() {
        PARKED.clear();
        parkedSeam = null;
        arriving = null;
        if (!on) return;
        for (List<GuiMessage> l : LISTS.values()) l.clear();
        COMMON.clear();
        UNREAD.clear();
    }

    // ---- across a switch between servers (0.1.153) ----------------------------------------------------------------------

    /**
     * What the chat held when its player left for another server of the same network: every tab's lines and unread
     * count, the lines of no channel, the tab shown. Held by the hop (CamaCraft Networking's chat keeper) between
     * {@link #keep} and {@link #restore}; nothing of it stays here meanwhile, so a hop that never arrives shows nothing.
     */
    public static final class Kept {
        /** Each tab's lines, newest first (the tabs shown, then the parked ones). */
        private final Map<String, Parked> tabs;
        /** The lines of no channel (the whole chat, where it had no tabs). */
        private final List<GuiMessage> common;
        /** What the chat is where the next server names no tabs: the talk tab's lines, or the whole chat. */
        private final List<GuiMessage> plain;
        @Nullable
        private final String viewed;

        private Kept(Map<String, Parked> tabs, List<GuiMessage> common, List<GuiMessage> plain, @Nullable String viewed) {
            this.tabs = tabs;
            this.common = common;
            this.plain = plain;
            this.viewed = viewed;
        }

        /** The ids of the tabs kept (for the log and the pack harness). */
        public List<String> tabIds() {
            return new ArrayList<>(tabs.keySet());
        }

        /** How many lines are kept in the tab {@code id} (for the pack harness). */
        public int lines(String id) {
            Parked p = tabs.get(id);
            return p == null ? 0 : p.lines().size();
        }
    }

    /** Whether tabs are carried across a switch: the patch, and {@code -Dcamafy.chatTabsCarry=false} turns it off. */
    public static boolean carryOn() {
        return patchOn() && !"false".equals(System.getProperty("camafy.chatTabsCarry"));
    }

    /**
     * Takes what the chat holds, for a switch to another server of the same network; called before the server is left
     * (leaving empties the chat and every tab). Null when nothing is carried (the patch or the switch off): the caller
     * keeps the chat's one list itself, as before.
     */
    @Nullable
    public static Kept keep() {
        if (!carryOn()) return null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui == null) return null;
        List<GuiMessage> shown = ((ChatTabsHolder) mc.gui.getChat()).camafy$allMessages();
        Map<String, Parked> out = new LinkedHashMap<>();
        List<GuiMessage> common;
        List<GuiMessage> plain;
        String wanted;
        if (on) {
            for (Tab t : tabs) {
                List<GuiMessage> l = LISTS.get(t.id());
                if (l != null) out.put(t.id(), new Parked(new ArrayList<>(l), t.id().equals(viewed) ? 0 : UNREAD.getOrDefault(t.id(), 0)));
            }
            common = new ArrayList<>(COMMON);
            Parked talk = out.get("talk");
            plain = talk != null ? talk.lines() : common;
            wanted = viewed;
        } else {
            // one history: all of it is of no channel, but for what a switch put below its seam for a tab list that never came
            plain = new ArrayList<>(shown);
            common = arriving == null ? plain : belowSeam(plain, arriving.common);
            wanted = arriving == null ? null : arriving.viewed;
        }
        // tabs parked since an earlier switch travel on, each with the lines of no channel that came since its seam
        List<GuiMessage> since = on ? COMMON : shown;
        for (Map.Entry<String, Parked> e : PARKED.entrySet()) {
            if (out.containsKey(e.getKey()) || out.size() >= PARKED_MAX) continue;
            out.put(e.getKey(), new Parked(belowSeam(since, e.getValue().lines()), e.getValue().unread()));
        }
        return new Kept(out, common, plain, wanted);
    }

    /**
     * Hands back what {@link #keep} took, once the next server's world is joined: {@code seam} is the line that marks
     * the switch ("Now on ..."). Returns false when nothing was done (the caller puts its own list back).
     */
    public static boolean restore(@Nullable Kept kept, Component seam) {
        if (kept == null || !carryOn()) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui == null) return false;
        ChatComponent chat = mc.gui.getChat();
        GuiMessage line = new GuiMessage(mc.gui.getGuiTicks(), seam, null, GuiMessageTag.system());
        PARKED.clear();
        PARKED.putAll(kept.tabs);
        parkedSeam = line;
        carriesRestored++;
        if (!on) {
            // this server's tab list has not come (or it names none): one history, as the talk tab was, until it does
            List<GuiMessage> all = ((ChatTabsHolder) chat).camafy$allMessages();
            all.add(line);
            all.addAll(kept.plain);
            trim(all);
            arriving = kept;
            chat.rescaleChat();
            return true;
        }
        // the tab list came first: each tab holds what this server sent so far; the seam and the carried lines go below
        arriving = null;
        COMMON.add(line);
        COMMON.addAll(kept.common);
        trim(COMMON);
        for (Tab t : tabs) {
            List<GuiMessage> l = LISTS.get(t.id());
            if (l == null) continue;
            Parked p = PARKED.remove(t.id());
            l.add(line);
            l.addAll(p != null ? p.lines() : kept.common);
            trim(l);
            if (p != null && p.unread() > 0) UNREAD.merge(t.id(), p.unread(), Integer::sum);
        }
        // the tab shown before the switch, where this server names it too (never a parked one); the one shown here otherwise
        boolean carried = kept.viewed != null && tab(kept.viewed) != null;
        String want = carried ? kept.viewed : viewed;
        show(chat, want);
        if (carried) ask(want);
        return true;
    }

    /**
     * The list a tab starts with: the lines of no channel; or, for a tab carried over a switch and parked, those down to
     * the seam and then the lines it held (its unread count with them).
     */
    private static List<GuiMessage> fresh(String id) {
        Parked p = PARKED.remove(id);
        if (p == null) return new ArrayList<>(COMMON);
        if (p.unread() > 0) UNREAD.merge(id, p.unread(), Integer::sum);
        return belowSeam(COMMON, p.lines());
    }

    /**
     * {@code list} down to the last switch's seam, then {@code carried}; all of {@code list} alone when the seam is not
     * in it (no switch, or a whole history has come since: the carried lines would be past the limit anyway).
     */
    private static List<GuiMessage> belowSeam(List<GuiMessage> list, List<GuiMessage> carried) {
        int at = -1;
        GuiMessage seam = parkedSeam;
        if (seam != null) {
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i) == seam) {
                    at = i;
                    break;
                }
            }
        }
        if (at < 0) return new ArrayList<>(list);
        List<GuiMessage> out = new ArrayList<>(list.subList(0, at + 1));
        out.addAll(carried);
        trim(out);
        return out;
    }

    private static void trim(List<GuiMessage> list) {
        int max = ChatView.historyLines();
        while (list.size() > max) list.remove(list.size() - 1);
    }

    /** The tabs carried over a switch that wait for a server to name them (for the pack harness). */
    public static List<String> parkedIds() {
        return new ArrayList<>(PARKED.keySet());
    }

    /** How many switches handed their tabs back (for the pack harness). */
    public static int carriesRestored() {
        return carriesRestored;
    }

    // ---- switching ----------------------------------------------------------------------------------------------------

    /** Shows the tab {@code id} (its lines, wrapped again as a resized chat's are). */
    private static void show(ChatComponent chat, String id) {
        List<GuiMessage> list = LISTS.get(id);
        if (list == null) return;
        viewed = id;
        UNREAD.remove(id);
        ((ChatTabsHolder) chat).camafy$setAllMessages(list);
        chat.rescaleChat();
    }

    /** Picks a tab from the client: shown at once; one the player may talk in is also asked of the server ({@code /ch <id>}). */
    public static void pick(String id) {
        Tab t = tab(id);
        Minecraft mc = Minecraft.getInstance();
        if (t == null || mc.gui == null) return;
        show(mc.gui.getChat(), id);
        ask(id);
    }

    /**
     * Asks the server for the channel of the tab {@code id} ({@code /ch <id>}): only for a tab the server names, in which
     * the player may talk, and which is not the channel the server says they talk on already.
     */
    private static void ask(String id) {
        Tab t = tab(id);
        Minecraft mc = Minecraft.getInstance();
        if (t == null || !t.canSend() || id.equals(active) || mc.player == null) return;
        if (mc.player.connection.getCommands().getRoot().getChild("ch") != null) mc.player.connection.sendCommand("ch " + id);
    }

    private static void disable(ChatComponent chat) {
        if (!on) return;
        Set<GuiMessage> all = new LinkedHashSet<>();
        List<GuiMessage> shownList = LISTS.get(viewed);
        if (shownList != null) all.addAll(shownList);
        for (List<GuiMessage> l : LISTS.values()) all.addAll(l);
        List<GuiMessage> merged = new ArrayList<>(all);
        merged.sort((a, b) -> Integer.compare(b.addedTime(), a.addedTime()));
        int max = ChatView.historyLines();
        while (merged.size() > max) merged.remove(merged.size() - 1);
        on = false;
        LISTS.clear();
        COMMON.clear();
        UNREAD.clear();
        tabs = List.of();
        ((ChatTabsHolder) chat).camafy$setAllMessages(merged);
        chat.rescaleChat();
    }

    private static void reset() {
        // a real disconnect, or the leaving half of a switch (which holds what keep() gave it): nothing stays here
        PARKED.clear();
        parkedSeam = null;
        arriving = null;
        PENDING.clear();
        armed = null;
        current = null;
        if (!on) return;
        on = false;
        LISTS.clear();
        COMMON.clear();
        UNREAD.clear();
        PENDING.clear();
        tabs = List.of();
        armed = null;
        current = null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui != null) ((ChatTabsHolder) mc.gui.getChat()).camafy$setAllMessages(new ArrayList<>());
    }

    @Nullable
    private static Tab tab(String id) {
        for (Tab t : tabs) if (t.id().equals(id)) return t;
        return null;
    }

    // ---- the row of tabs ----------------------------------------------------------------------------------------------

    private static final int HEIGHT = 11;

    private static void render(GuiGraphics g, int screenHeight, int mouseX, int mouseY) {
        Font font = Minecraft.getInstance().font;
        int x = 2;
        int y1 = screenHeight - 15;
        int y0 = y1 - HEIGHT;
        List<Box> out = new ArrayList<>(tabs.size());
        for (Tab t : tabs) {
            boolean shown = t.id().equals(viewed);
            int unread = shown ? 0 : UNREAD.getOrDefault(t.id(), 0);
            Component label = t.canSend() ? t.label() : t.label().copy().withStyle(ChatFormatting.ITALIC);
            String count = unread <= 0 ? "" : " " + (unread > 99 ? "99+" : unread);
            int w = font.width(label) + font.width(count) + 8;
            boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y0 && mouseY < y1;
            g.fill(x, y0, x + w, y1, shown ? 0xE0404040 : hover ? 0xC0202020 : 0xA0000000);
            int colour = 0xFF000000 | (t.colour() & 0xFFFFFF);
            // the tab shown: white on a lighter ground, underlined in its channel's colour; the others in that colour, dimmed
            if (shown) g.fill(x, y1 - 2, x + w, y1, colour);
            int dim = 0xFF000000 | ((colour >> 1) & 0x7F7F7F) + 0x303030;
            int text = shown ? 0xFFFFFFFF : hover ? colour : dim;
            g.drawString(font, label, x + 4, y0 + 2, text, false);
            if (!count.isEmpty()) g.drawString(font, count, x + 4 + font.width(label), y0 + 2, 0xFFFFFF55, false);
            out.add(new Box(t.id(), x, y0, x + w, y1));
            x += w + 2;
        }
        boxes = out;
    }

    private static boolean click(double mouseX, double mouseY) {
        for (Box b : boxes) {
            if (mouseX >= b.x0() && mouseX < b.x1() && mouseY >= b.y0() && mouseY < b.y1()) {
                pick(b.id());
                return true;
            }
        }
        return false;
    }
}
