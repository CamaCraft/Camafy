package net.camacraft.camafy.skin;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.camacraft.camafy.Camafy;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Another skin on a player (0.1.134; library code, inert until a mod sets one): a player (or anything clients list as
 * one, such as a Camafy NPC's entry) is drawn in a skin Mojang signed for some other account. {@link #set} puts the
 * skin's {@code textures} property on the player's profile on the server, so players who log in later get it with the
 * player list, and tells every client with Camafy over {@code camafy:skin} (clientbound, optional), where the entry's
 * textures are swapped at once: no respawn, no relog, and the player sees it on themselves. {@link #fetch} finds the
 * skin of an account by name: an online player's from their profile, anyone else's through the game's own
 * asynchronous profile lookup (never on the server thread), cached and rate-limited.
 *
 * <p>Only signed skins are shown: a client draws nothing else (it checks Mojang's signature itself), so a value
 * without one is refused here. Nothing is saved: the mod that gives a skin keeps it and sets it again at each login.
 * Server thread unless said otherwise.</p>
 */
public final class PlayerSkins {
    /** A skin: the account it was read from (for messages), Mojang's {@code textures} value and its signature. */
    public record Skin(String owner, String value, String signature) {
        public Skin {
            owner = owner == null ? "" : owner;
            value = value == null ? "" : value;
            signature = signature == null ? "" : signature;
        }

        /** Whether clients will draw it. */
        public boolean signed() {
            return !value.isEmpty() && !signature.isEmpty();
        }
    }

    /** What a lookup brought: the skin, or why there is none. */
    public record Fetched(@Nullable Skin skin, String problem) {
        public boolean found() {
            return skin != null;
        }
    }

    static final String TEXTURES = "textures";
    /** Lookups that go out to Mojang, a minute. */
    public static final int LOOKUPS_PER_MINUTE = 20;
    private static final long CACHE_MS = 10 * 60_000L;
    private static final long MISS_MS = 60_000L;

    private record Cached(@Nullable Skin skin, long until) {}

    /** The skin each player is shown in now. */
    private static final Map<UUID, Skin> SHOWN = new ConcurrentHashMap<>();
    /** The own skin of players shown in another ("" value: their profile had none). */
    private static final Map<UUID, Skin> OWN = new ConcurrentHashMap<>();
    private static final Map<String, Cached> CACHE = new ConcurrentHashMap<>();
    private static final ArrayDeque<Long> LOOKUPS = new ArrayDeque<>();
    private static boolean registered;

    private PlayerSkins() {}

    /** Called once from Camafy's constructor. */
    public static synchronized void init(IEventBus forge) {
        if (registered) return;
        registered = true;
        SkinNet.init();
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (!(e.getEntity() instanceof ServerPlayer p) || SHOWN.isEmpty() || !SkinNet.NET.hasChannel(p)) return;
            SHOWN.forEach((id, skin) -> SkinNet.NET.toPlayer(p, new SkinNet.Show(id, skin.value(), skin.signature(), false)));
        });
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            SHOWN.remove(e.getEntity().getUUID());
            OWN.remove(e.getEntity().getUUID());
        });
        forge.addListener((ServerStoppedEvent e) -> {
            SHOWN.clear();
            OWN.clear();
        });
    }

    /**
     * Shows {@code id} in {@code skin}, or with null in their own skin again. False when the skin isn't signed (nothing
     * changes then). {@code id} is a player online here, or any entry clients list (an NPC shown as a player).
     */
    public static boolean set(MinecraftServer server, UUID id, @Nullable Skin skin) {
        if (server == null || id == null) return false;
        if (skin != null && !skin.signed()) return false;
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (skin == null) {
            if (SHOWN.remove(id) == null) return true;
            Skin own = OWN.remove(id);
            if (player != null) put(player.getGameProfile(), own);
            broadcast(server, new SkinNet.Show(id, own == null ? "" : own.value(), own == null ? "" : own.signature(), true));
            return true;
        }
        if (player != null) {
            OWN.computeIfAbsent(id, k -> of(player.getGameProfile()));
            put(player.getGameProfile(), skin);
        }
        SHOWN.put(id, skin);
        broadcast(server, new SkinNet.Show(id, skin.value(), skin.signature(), false));
        return true;
    }

    /** The skin a mod gave {@code id}, or null while they wear their own. */
    @Nullable
    public static Skin shown(UUID id) {
        return id == null ? null : SHOWN.get(id);
    }

    /** The player's own skin (what their account brought), whatever they are shown in; its value is "" when they have none. */
    public static Skin own(ServerPlayer player) {
        Skin own = OWN.get(player.getUUID());
        return own != null ? own : of(player.getGameProfile());
    }

    /** The skin on a profile ("" value and signature when it has none). */
    public static Skin of(GameProfile profile) {
        for (Property p : profile.getProperties().get(TEXTURES)) {
            return new Skin(profile.getName(), p.getValue(), p.getSignature() == null ? "" : p.getSignature());
        }
        return new Skin(profile.getName(), "", "");
    }

    private static void put(GameProfile profile, @Nullable Skin skin) {
        PropertyMap props = profile.getProperties();
        props.removeAll(TEXTURES);
        if (skin != null && !skin.value().isEmpty()) {
            props.put(TEXTURES, new Property(TEXTURES, skin.value(), skin.signature().isEmpty() ? null : skin.signature()));
        }
    }

    private static void broadcast(MinecraftServer server, SkinNet.Show message) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) if (SkinNet.NET.hasChannel(p)) SkinNet.NET.toPlayer(p, message);
    }

    // ------------------------------------------------------------------ the skin a player is seen in, anywhere (0.1.152)

    /**
     * What keeps the skins players wear on the network (a mod that gives skins and saves them, as CamaCraft Social's
     * {@code /skin}): the skin {@code player} wears, or null when they wear their own. Any thread; never throws.
     */
    @FunctionalInterface
    public interface Keeper {
        java.util.concurrent.CompletableFuture<Skin> worn(UUID player);
    }

    private static volatile Keeper keeper;

    /** Registers the keeper of the skins worn on the network (one per server; a later one replaces it). At mod construction. */
    public static void setKeeper(@Nullable Keeper k) {
        keeper = k;
    }

    /**
     * The skin {@code id} is seen in, for a picture of them (a profile's face): online here, the one on their profile
     * (a given skin included, their account's otherwise); elsewhere (offline, on another server of the network), the
     * one the {@link Keeper} says they wear. Null when neither knows: their account's own skin then, which a client
     * asks Mojang for by the UUID (Camafy's screens' {@code head} with its {@code uuid}). Server thread; the answer may
     * come on another thread and never fails.
     */
    public static java.util.concurrent.CompletableFuture<Skin> seenIn(MinecraftServer server, UUID id) {
        if (server == null || id == null) return java.util.concurrent.CompletableFuture.completedFuture(null);
        ServerPlayer here = server.getPlayerList().getPlayer(id);
        if (here != null) {
            Skin s = of(here.getGameProfile());
            return java.util.concurrent.CompletableFuture.completedFuture(s.signed() ? s : null);
        }
        Keeper k = keeper;
        if (k == null) return java.util.concurrent.CompletableFuture.completedFuture(null);
        try {
            java.util.concurrent.CompletableFuture<Skin> f = k.worn(id);
            return f == null ? java.util.concurrent.CompletableFuture.completedFuture(null)
                    : f.thenApply(s -> s != null && s.signed() ? s : null).exceptionally(t -> null);
        } catch (RuntimeException e) {
            return java.util.concurrent.CompletableFuture.completedFuture(null);
        }
    }

    // ------------------------------------------------------------------ looking a skin up

    /**
     * The skin of the account called {@code name}: {@code then} runs on the server thread with it, or with why there
     * is none (no such account, Mojang not reached, too many lookups). A player online here answers at once from their
     * profile (their own skin, even while shown in another); other names are looked up off the server thread, at most
     * {@link #LOOKUPS_PER_MINUTE} a minute, an answer kept ten minutes.
     */
    public static void fetch(MinecraftServer server, String name, Consumer<Fetched> then) {
        if (server == null || name == null || !name.matches("[A-Za-z0-9_]{1,16}")) {
            then.accept(new Fetched(null, "That isn't an account name."));
            return;
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!p.getGameProfile().getName().equalsIgnoreCase(name)) continue;
            Skin own = own(p);
            if (own.signed()) {
                then.accept(new Fetched(new Skin(p.getGameProfile().getName(), own.value(), own.signature()), ""));
                return;
            }
        }
        String key = name.toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        Cached c = CACHE.get(key);
        if (c != null && c.until > now) {
            then.accept(new Fetched(c.skin, c.skin == null ? "No signed skin was found for " + name + "." : ""));
            return;
        }
        synchronized (LOOKUPS) {
            while (!LOOKUPS.isEmpty() && now - LOOKUPS.peekFirst() > 60_000L) LOOKUPS.pollFirst();
            if (LOOKUPS.size() >= LOOKUPS_PER_MINUTE) {
                then.accept(new Fetched(null, "Too many skin lookups right now: try again in a minute."));
                return;
            }
            LOOKUPS.addLast(now);
        }
        try {
            SkullBlockEntity.updateGameprofile(new GameProfile(null, name), profile -> server.execute(() -> {
                Skin found = profile == null ? null : of(profile);
                Skin skin = found != null && found.signed() ? found : null;
                CACHE.put(key, new Cached(skin, System.currentTimeMillis() + (skin == null ? MISS_MS : CACHE_MS)));
                if (CACHE.size() > 512) CACHE.values().removeIf(v -> v.until < System.currentTimeMillis());
                then.accept(new Fetched(skin, skin == null ? "No signed skin was found for " + name
                        + " (no such account, or Mojang couldn't be reached)." : ""));
            }));
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] skins: the lookup of {} failed", name, e);
            then.accept(new Fetched(null, "The skin lookup failed."));
        }
    }
}
