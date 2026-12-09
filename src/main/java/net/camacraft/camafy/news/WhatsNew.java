package net.camacraft.camafy.news;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.announce.AnnounceConfig;
import net.camacraft.camafy.announce.Announcement;
import net.camacraft.camafy.combat.Combat;
import net.camacraft.camafy.minigame.MatchPolicies;
import net.camacraft.camafy.protection.LoginProtection;
import net.camacraft.camafy.screen.ServerScreens;
import net.camacraft.camafy.storage.Storage;
import net.camacraft.camafy.storage.StorageNamespace;
import net.camacraft.camafy.storage.StorageResult;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The "what's new" screen (0.1.147): the first time a player logs in after a post tagged as an update appeared
 * ({@code [news] whatsNewTags}), the newest such post opens once, when the player is in control and nothing else
 * holds them (no match or queue, no fight, no other screen or container open, login protection over). After
 * {@code whatsNewWaitSeconds} without such a moment, or for a client that can't draw screens, a chat line with a link
 * to it is sent instead. Which updates a player has had is kept on the shared storage ({@code camafy.news}, one record
 * per player), so it happens once for the whole network. A player the news has never seen (a new player, or every
 * player on the day the news is set up) is only noted: the updates of that moment count as seen.
 */
final class WhatsNew {
    static final String NAMESPACE = "camafy.news";
    static final int MAX_KNOWN = 200;
    private static StorageNamespace ns;

    private static final class Pending {
        final UUID player;
        long since;
        boolean asked;
        @Nullable
        NewsPost post;
        int more;
        List<String> ids = List.of();

        Pending(UUID player, long since) {
            this.player = player;
            this.since = since;
        }
    }

    private static final Map<UUID, Pending> PENDING = new HashMap<>();
    private static int shownScreens, shownLines, noted;

    private WhatsNew() {}

    static void init(IEventBus forge) {
        ns = Storage.namespace(NAMESPACE);
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p && NewsConfig.active() && NewsConfig.whatsNew()) {
                PENDING.put(p.getUUID(), new Pending(p.getUUID(), System.currentTimeMillis()));
            }
        });
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> PENDING.remove(e.getEntity().getUUID()));
    }

    static void clear() {
        PENDING.clear();
    }

    /** Runs the login check for a player now, as if they had just logged in and the wait were over (staff, tests). */
    static void check(ServerPlayer player) {
        PENDING.put(player.getUUID(), new Pending(player.getUUID(), System.currentTimeMillis() - NewsConfig.whatsNewDelaySeconds() * 1000L));
    }

    /** The player sees the newest update again at their next login (staff, tests). */
    static void reset(ServerPlayer player) {
        ns.update(player.getUUID(), v -> {
            JsonObject next = v == null ? new JsonObject() : v;
            next.add("known", new JsonArray());
            return next;
        });
    }

    static int pending() {
        return PENDING.size();
    }

    static String counts() {
        return shownScreens + " screens, " + shownLines + " chat lines, " + noted + " players noted";
    }

    /** Every second on the server thread. */
    static void tick(MinecraftServer server) {
        if (PENDING.isEmpty()) return;
        long now = System.currentTimeMillis();
        long delay = NewsConfig.whatsNewDelaySeconds() * 1000L, wait = NewsConfig.whatsNewWaitSeconds() * 1000L;
        for (Iterator<Pending> it = PENDING.values().iterator(); it.hasNext(); ) {
            Pending p = it.next();
            ServerPlayer player = server.getPlayerList().getPlayer(p.player);
            if (player == null || !NewsConfig.active() || !NewsConfig.whatsNew()) {
                it.remove();
                continue;
            }
            if (p.post == null) {
                if (p.asked) {
                    if (now - p.since > delay + wait + 60_000L) it.remove();   // the store never answered
                    continue;
                }
                if (NewsFeed.current() == null) {
                    if (now - p.since > delay + wait) it.remove();   // no news to judge by: next login
                    continue;
                }
                p.asked = true;
                ns.get(p.player).thenAccept(r -> server.execute(() -> decide(server, p, r)));
                continue;
            }
            if (now - p.since < delay) continue;
            if (!ServerScreens.canShow(player)) {
                chatLine(player, p);
                it.remove();
                continue;
            }
            if (busy(player)) {
                if (now - p.since >= delay + wait) {
                    chatLine(player, p);
                    it.remove();
                }
                continue;
            }
            it.remove();
            if (NewsScreens.openPost(player, p.post, true, p.more) == ServerScreens.Shown.SCREEN) {
                shownScreens++;
                seen(p);
            } else {
                chatLine(player, p);
            }
        }
    }

    private static void decide(MinecraftServer server, Pending p, StorageResult r) {
        if (PENDING.get(p.player) != p) return;
        if (!r.ok()) {
            // without the store there is no telling what the player has had: nothing, rather than every login
            PENDING.remove(p.player);
            return;
        }
        NewsFeed.Snapshot s = NewsFeed.current();
        if (s == null) {
            PENDING.remove(p.player);
            return;
        }
        List<String> tags = NewsConfig.whatsNewTags();
        List<NewsPost> updates = new ArrayList<>();
        for (NewsPost post : s.posts()) if (post.hasAny(tags)) updates.add(post);
        updates.sort(Comparator.comparing((NewsPost x) -> x.date() == null ? Instant.MIN : x.date()).reversed());
        List<String> ids = new ArrayList<>();
        for (NewsPost post : updates) ids.add(post.id());
        p.ids = ids;
        if (!r.record().exists()) {
            noted++;
            PENDING.remove(p.player);
            remember(p.player, ids, null);
            return;
        }
        Set<String> known = known(r.record().value());
        Instant cutoff = Instant.now().minusSeconds(NewsConfig.whatsNewMaxAgeDays() * 86_400L);
        List<NewsPost> unseen = new ArrayList<>();
        for (NewsPost post : updates) {
            if (known.contains(post.id())) continue;
            if (post.date() != null && post.date().isBefore(cutoff)) continue;
            unseen.add(post);
        }
        if (unseen.isEmpty()) {
            PENDING.remove(p.player);
            return;
        }
        p.post = unseen.get(0);
        p.more = unseen.size() - 1;
    }

    private static boolean busy(ServerPlayer player) {
        return LoginProtection.isProtected(player) || Combat.isTagged(player) || MatchPolicies.inMatch(player) || MatchPolicies.inQueue(player)
                || ServerScreens.session(player) != null || player.containerMenu != player.inventoryMenu || player.isSleeping()
                || player.isDeadOrDying();
    }

    private static void chatLine(ServerPlayer player, Pending p) {
        NewsPost post = p.post;
        if (post == null) return;
        MutableComponent line = Component.literal("[News] ").withStyle(ChatFormatting.GOLD)
                .append(Component.literal("What's new: ").withStyle(ChatFormatting.YELLOW))
                .append(Component.literal(post.title()).withStyle(ChatFormatting.WHITE));
        if (p.more > 0) line.append(Component.literal(" (and " + p.more + " more)").withStyle(ChatFormatting.GRAY));
        line.append(Component.literal(" "));
        line.append(Component.literal("[Read]").withStyle(Style.EMPTY.withColor(ChatFormatting.AQUA).withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/news read " + post.key()))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("Open it")))));
        player.sendSystemMessage(line);
        ResourceLocation id = AnnounceConfig.defaultSound();
        if (id != null && !id.equals(Announcement.NO_SOUND)) {
            SoundEvent sound = ForgeRegistries.SOUND_EVENTS.getValue(id);
            if (sound != null) player.playNotifySound(sound, SoundSource.MASTER, 1f, 1f);
        }
        shownLines++;
        seen(p);
    }

    private static void seen(Pending p) {
        remember(p.player, p.ids, p.post == null ? null : p.post.id());
    }

    private static void remember(UUID player, List<String> ids, @Nullable String shown) {
        long now = System.currentTimeMillis();
        ns.update(player, v -> {
            JsonObject next = v == null ? new JsonObject() : v;
            LinkedHashSet<String> known = new LinkedHashSet<>(known(next));
            known.addAll(ids);
            List<String> list = new ArrayList<>(known);
            if (list.size() > MAX_KNOWN) list = list.subList(list.size() - MAX_KNOWN, list.size());
            JsonArray arr = new JsonArray();
            for (String id : list) arr.add(id);
            next.add("known", arr);
            next.addProperty("at", now);
            if (shown != null) next.addProperty("shown", shown);
            return next;
        }).thenAccept(r -> {
            if (!r.ok()) Camafy.LOGGER.debug("[Camafy] News: what {} has seen could not be kept: {}", player, r);
        });
    }

    private static Set<String> known(@Nullable JsonObject value) {
        Set<String> out = new LinkedHashSet<>();
        if (value == null || !value.has("known") || !value.get("known").isJsonArray()) return out;
        for (JsonElement e : value.getAsJsonArray("known")) if (e.isJsonPrimitive()) out.add(e.getAsString());
        return out;
    }
}
