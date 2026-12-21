package net.camacraft.camafy.compat.waterframes;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.network.NetworkEvent;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Patch {@code waterframes_links} (0.1.144): the server's list of the sites WaterFrames 3's frames, TVs and projectors
 * may show. WaterFrames 2 had such a list ({@code [waterframes.permissions.whitelist]}); 3.0 has none, so on a public
 * server any player could put any link on a display and every client near it would load it (and show that site its
 * address).
 *
 * <p>Judged on the server only, where a link is saved: WaterFrames' {@code DisplayData.sync} (the screen's settings
 * packet, its link) and {@code DisplayData.syncList} (the playlist packet, every entry), reached from the block's screen
 * and from a bound remote's reach alike, and {@code /waterframes edit <pos> url} ({@code mixin.waterframes}). A link
 * that isn't allowed refuses the whole packet: nothing of it is saved, the block keeps what it had and is sent to the
 * clients again, and the player is told once in chat. Only a new link is judged: one already on the block (its link or
 * a playlist entry) passes, so blocks that hold an older link keep working and can be edited. Players with
 * {@code camafy.waterframes.anylink} (operators, level 2) may save any link.
 *
 * <p>The matching is WaterFrames 2's: a link's host matches an entry when it is the entry or ends with {@code "." +
 * entry}; {@code blacklistMode} refuses the matches and allows the rest; WaterMedia's {@code water://} links (their
 * place is set by WaterMedia on each client, not by the link) are allowed; a link without a scheme or a host (a local
 * file, a bare path) or one that doesn't read as a URI is refused. Hosts are compared in lower case.
 *
 * <p>Clients with Camafy get the rules over {@code camafy:waterframes} (optional, clientbound) as a display's screen
 * opens, so the URL box marks a link the server would refuse ({@code client.compat.waterframes.WaterFramesLinksClient});
 * the server decides either way.
 */
public final class WaterFramesLinks {
    public static final String PATCH = "waterframes_links";
    /** {@code camafy.waterframes.anylink}: may save any link on a display. */
    public static final String NODE = "waterframes.anylink";
    public static final int NODE_LEVEL = 2;
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("waterframes"), "1");
    /** WaterFrames refuses a playlist longer than this itself (its 30000 bytes): such a packet is left to it. */
    private static final int MAX_LIST_CHARS = 30000;
    private static final long TELL_AGAIN_MS = 3000;

    public enum Verdict { ALLOWED, SITE_REFUSED, NO_SITE }

    /** What the list says: on or off, a blacklist or an allow-list, the hosts (lower case). */
    public record Rules(boolean enabled, boolean blacklist, List<String> hosts) {}

    private static final Map<UUID, Told> TOLD = new ConcurrentHashMap<>();
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();
    private static boolean registered;

    private record Told(String what, long at) {}

    private WaterFramesLinks() {}

    /** Called once from Camafy's constructor. */
    public static synchronized void init(IEventBus forge) {
        if (registered) return;
        registered = true;
        NET.clientbound(ClientRules.class, ClientRules::encode, ClientRules::decode, ClientRules::handle);
        if (!Patches.isOn(PATCH)) return;
        Permissions.entry(Camafy.MODID, NODE, NODE_LEVEL);
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> TOLD.remove(e.getEntity().getUUID()));
    }

    // ---- the judgement ----------------------------------------------------------------------------------------------

    /** What the rules say of {@code url} (an empty link, which clears a display, is always allowed). */
    public static Verdict judge(String url, Rules rules) {
        if (url == null || url.isEmpty() || !rules.enabled()) return Verdict.ALLOWED;
        if (url.regionMatches(true, 0, "water://", 0, 8)) return Verdict.ALLOWED;
        String host = host(url);
        if (host == null) return Verdict.NO_SITE;
        return listed(host, rules.hosts()) != rules.blacklist() ? Verdict.ALLOWED : Verdict.SITE_REFUSED;
    }

    /** The link's host in lower case, or null for a link without a scheme or a host, or one that isn't a URI. */
    public static String host(String url) {
        try {
            URI uri = new URI(url);
            if (uri.getScheme() == null) return null;
            String host = uri.getHost();
            return host == null || host.isEmpty() ? null : host.toLowerCase(Locale.ROOT);
        } catch (URISyntaxException e) {
            return null;
        }
    }

    static boolean listed(String host, List<String> hosts) {
        for (String h : hosts) {
            if (host.equals(h)) return true;
            int at = host.length() - h.length() - 1;
            if (at > 0 && host.charAt(at) == '.' && host.endsWith(h)) return true;
        }
        return false;
    }

    /** Whether {@code player} may save any link (the permission, or the operator level standing for it). */
    public static boolean mayUseAnyLink(ServerPlayer player) {
        return Permissions.has(player, Camafy.MODID, NODE, NODE_LEVEL);
    }

    // ---- the server's hooks (mixin.waterframes) ---------------------------------------------------------------------

    /** {@code DisplayData.sync(tile, player, nbt)}: true refuses the packet (the mixin cancels it). Server thread. */
    public static boolean refusesSync(Object tile, Player player, CompoundTag nbt) {
        if (!(player instanceof ServerPlayer sp) || nbt == null || !nbt.contains("url", Tag.TAG_STRING)) return false;
        String url = nbt.getString("url");
        Rules rules = WaterFramesLinksConfig.rules();
        Verdict v = judge(url, rules);
        if (v == Verdict.ALLOWED || linksOn(tile).contains(url) || mayUseAnyLink(sp)) return false;
        refuse(tile, sp, url, v, 1);
        return true;
    }

    /** {@code DisplayData.syncList(tile, player, nbt)}: true refuses the playlist (every new entry is judged). */
    public static boolean refusesList(Object tile, Player player, CompoundTag nbt) {
        if (!(player instanceof ServerPlayer sp) || nbt == null) return false;
        String lines = nbt.getString("uri_list");
        if (lines.isEmpty() || lines.length() > MAX_LIST_CHARS) return false;
        Rules rules = WaterFramesLinksConfig.rules();
        if (!rules.enabled()) return false;
        String first = null;
        Verdict firstVerdict = null;
        int refused = 0;
        Set<String> on = null;
        for (String line : lines.split("\n")) {
            String url = entryUrl(line);
            Verdict v = judge(url, rules);
            if (v == Verdict.ALLOWED) continue;
            if (on == null) on = linksOn(tile);
            if (on.contains(url)) continue;
            if (first == null) {
                first = url;
                firstVerdict = v;
            }
            refused++;
        }
        if (refused == 0 || mayUseAnyLink(sp)) return false;
        refuse(tile, sp, first, firstVerdict, refused);
        return true;
    }

    /** {@code WaterFramesCommand.setUrl(tile, source, url)}: true refuses the command (it then answers 2). */
    public static boolean refusesCommand(Object tile, CommandSourceStack source, String url) {
        if (tile == null || url == null) return false;
        Verdict v = judge(url, WaterFramesLinksConfig.rules());
        if (v == Verdict.ALLOWED || linksOn(tile).contains(url) || Permissions.has(source, Camafy.MODID, NODE, NODE_LEVEL)) return false;
        source.sendFailure(refusal(url, v, 1));
        Camafy.LOGGER.info("[Camafy] [waterframes] refused /waterframes edit url by {}: {}", source.getTextName(), shorten(url));
        return true;
    }

    /** {@code DisplayNetwork.openScreen(player, pos, remote)}: the rules go to the player's client as the screen opens. */
    public static void beforeScreen(ServerPlayer player) {
        if (player == null || !NET.hasChannel(player)) return;
        Rules rules = WaterFramesLinksConfig.rules();
        NET.toPlayer(player, new ClientRules(rules.enabled(), rules.blacklist(), rules.hosts(), mayUseAnyLink(player)));
    }

    /** A playlist line's link, as WaterFrames reads it: the line up to its first tab, trimmed. */
    static String entryUrl(String line) {
        String s = line.trim();
        int tab = s.indexOf('\t');
        return (tab >= 0 ? s.substring(0, tab) : s).trim();
    }

    private static void refuse(Object tile, ServerPlayer player, String url, Verdict v, int count) {
        Component why = refusal(url, v, count);
        String key = why.getString();
        long now = Util.getMillis();
        Told last = TOLD.get(player.getUUID());
        if (last == null || !last.what().equals(key) || now - last.at() > TELL_AGAIN_MS) {
            TOLD.put(player.getUUID(), new Told(key, now));
            player.sendSystemMessage(why);
            Camafy.LOGGER.info("[Camafy] [waterframes] refused {} link(s) from {}: {}", count, player.getGameProfile().getName(), shorten(url));
        }
        resend(tile);
    }

    /** The line a refused player reads. */
    public static Component refusal(String url, Verdict v, int count) {
        String more = count > 1 ? " (" + count + " links)" : "";
        if (v == Verdict.NO_SITE) {
            return Component.translatableWithFallback("camafy.waterframes.links.no_site",
                    "Only links to websites can be shown on frames, TVs and projectors here%s. The link wasn't saved.", more)
                    .withStyle(ChatFormatting.RED);
        }
        String host = host(url);
        return Component.translatableWithFallback("camafy.waterframes.links.refused",
                "Links from %s can't be shown on frames, TVs and projectors on this server%s. The link wasn't saved.",
                host == null ? "?" : host, more).withStyle(ChatFormatting.RED);
    }

    private static String shorten(String url) {
        return url == null ? "" : url.length() > 200 ? url.substring(0, 200) + "..." : url;
    }

    // ---- the display's own data, read by name (WaterFrames 3: DisplayTile.data, DisplayData.url and .playlist) -----

    private static final String TILE = "me.srrapero720.waterframes.common.block.entity.DisplayTile";
    private static final String DATA = "me.srrapero720.waterframes.common.block.data.DisplayData";
    /**
     * {@code DisplayTile.data} and {@code DisplayTile.setDirty()}, one member each through a method handle:
     * {@code getField}/{@code getMethod} load the types of every public member of the class, and {@code DisplayTile.display}
     * is WaterFrames' client {@code Display} (a texture), so on a dedicated server they threw {@code NoClassDefFoundError},
     * which no catch here took: a refused link stopped the server.
     */
    private static volatile MethodHandle dataGetter;
    private static volatile MethodHandle setDirtyHandle;
    private static volatile Field urlField;
    private static volatile Field playlistField;
    private static volatile Method entryUrlMethod;

    private static Class<?> tileClass(Object tile) throws ClassNotFoundException {
        for (Class<?> c = tile.getClass(); c != null; c = c.getSuperclass()) {
            if (TILE.equals(c.getName())) return c;
        }
        throw new ClassNotFoundException(TILE + " (the display is a " + tile.getClass().getName() + ")");
    }

    /** The links the display holds now: its link and every playlist entry's (empty when they can't be read). */
    static Set<String> linksOn(Object tile) {
        Set<String> out = new HashSet<>();
        try {
            MethodHandle dg = dataGetter;
            if (dg == null) {
                Class<?> tc = tileClass(tile);
                dataGetter = dg = MethodHandles.publicLookup().findGetter(tc, "data", Class.forName(DATA, false, tc.getClassLoader()));
            }
            Object data = dg.invoke(tile);
            if (data == null) return out;
            Field uf = urlField;
            Field pf = playlistField;
            if (uf == null || pf == null || !uf.getDeclaringClass().isInstance(data)) {
                urlField = uf = data.getClass().getField("url");
                playlistField = pf = data.getClass().getField("playlist");
            }
            Object url = uf.get(data);
            if (url instanceof String s && !s.isEmpty()) out.add(s);
            if (pf.get(data) instanceof List<?> list) {
                for (Object entry : new ArrayList<>(list)) {
                    if (entry == null) continue;
                    Method m = entryUrlMethod;
                    if (m == null || !m.getDeclaringClass().isInstance(entry)) entryUrlMethod = m = entry.getClass().getMethod("url");
                    if (m.invoke(entry) instanceof String s && !s.isEmpty()) out.add(s);
                }
            }
        } catch (VirtualMachineError e) {
            throw e;
        } catch (Throwable e) { // a LinkageError too: an unreadable display must never stop the server
            if (WARNED.add("links")) Camafy.LOGGER.warn("[Camafy] [waterframes] can't read a display's links ({}): every link counts as new", e.toString());
        }
        return out;
    }

    /** Sends the display's data (unchanged) to the clients again, as WaterFrames does after its own refusals. */
    private static void resend(Object tile) {
        try {
            MethodHandle m = setDirtyHandle;
            if (m == null) setDirtyHandle = m = MethodHandles.publicLookup().findVirtual(tileClass(tile), "setDirty", MethodType.methodType(void.class));
            m.invoke(tile);
        } catch (VirtualMachineError e) {
            throw e;
        } catch (Throwable e) {
            if (WARNED.add("resend")) Camafy.LOGGER.warn("[Camafy] [waterframes] can't send a display's data again ({})", e.toString());
        }
    }

    // ---- camafy:waterframes ------------------------------------------------------------------------------------------

    /** The rules and whether this player may save any link, for the URL box ({@code WaterFramesLinksClient}). */
    public record ClientRules(boolean enabled, boolean blacklist, List<String> hosts, boolean anyLink) {
        private static final int MAX_HOSTS = 4096;

        static void encode(ClientRules m, FriendlyByteBuf buf) {
            buf.writeBoolean(m.enabled);
            buf.writeBoolean(m.blacklist);
            buf.writeBoolean(m.anyLink);
            buf.writeVarInt(m.hosts.size());
            for (String h : m.hosts) buf.writeUtf(h, 255);
        }

        static ClientRules decode(FriendlyByteBuf buf) {
            boolean enabled = buf.readBoolean();
            boolean blacklist = buf.readBoolean();
            boolean anyLink = buf.readBoolean();
            int n = buf.readVarInt();
            if (n < 0 || n > MAX_HOSTS) throw new IllegalArgumentException("too many hosts: " + n);
            List<String> hosts = new ArrayList<>(n);
            for (int i = 0; i < n; i++) hosts.add(buf.readUtf(255));
            return new ClientRules(enabled, blacklist, List.copyOf(hosts), anyLink);
        }

        static void handle(ClientRules m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.compat.waterframes.WaterFramesLinksClient.received(m));
        }

        public Rules rules() {
            return new Rules(enabled, blacklist, hosts);
        }
    }
}
