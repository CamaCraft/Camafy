package net.camacraft.camafy.client.screen;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import com.mojang.authlib.properties.Property;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.SkullBlockEntity;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The faces of server screens' {@code head} elements (0.1.152): the skin a player is seen in, wherever they are.
 *
 * <p>Before, a player not in this client's player list (offline, or on another server of the network) was drawn as
 * a player-head item named by a string, made new every frame: the game's item renderer takes such a name, starts its
 * own lookup and writes the answer into that item, which the next frame no longer had, and draws the unanswered
 * profile, so every such face was a default skin.</p>
 *
 * <p>Now, in this order: the player's entry in the player list (what everyone here sees, a {@code /skin} included);
 * else the skin the server sent with the element ({@code textures} and {@code signature}: the {@code textures}
 * property Mojang signed, as a server has it for a player it knows; checked against Mojang's key, no request); else the
 * account's own skin asked of Mojang by its UUID ({@code uuid}, an online-mode UUID only); else by name. Each face is
 * asked once and kept for the session (at most {@link #MAX} faces; at most {@link #ASKS_PER_MINUTE} new questions to
 * Mojang a minute, a face that got no answer asked again after a minute, three times at most), off the render thread
 * through the game's skin manager, which keeps downloaded skins on disk. The default skin of the UUID stands in while
 * a face loads. Render thread.</p>
 */
final class ScreenHeads {
    /** Where a face came from. */
    enum Source { LIST, TEXTURES, ACCOUNT, NAME, NONE }

    static final int MAX = 256;
    static final int ASKS_PER_MINUTE = 20;
    private static final long AGAIN_MS = 60_000L;
    private static final int TRIES = 3;

    private static final class Face {
        final Source source;
        final UUID id;
        volatile ResourceLocation skin;
        int tries;
        long askedAt;

        Face(Source source, UUID id) {
            this.source = source;
            this.id = id;
        }
    }

    private static final Map<String, Face> FACES = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Face> eldest) {
            return size() > MAX;
        }
    };
    private static final ArrayDeque<Long> ASKED = new ArrayDeque<>();
    /** Questions to Mojang asked this session (for tests). */
    static volatile int asked;

    private ScreenHeads() {}

    /** What a head element names: the text of {@code player}, and its optional {@code uuid}, {@code textures}, {@code signature}. */
    record Who(@Nullable UUID id, String name, String textures, String signature, String key) {
        static Who of(String player, String uuid, String textures, String signature) {
            UUID id = parse(uuid);
            String name = player == null ? "" : player;
            if (id == null && name.length() == 36) {
                id = parse(name);
                if (id != null) name = "";
            } else if (name.length() > 16) {
                name = "";
            }
            String tx = textures == null ? "" : textures;
            String key = (id != null ? id.toString() : name.toLowerCase(java.util.Locale.ROOT)) + "|" + tx.hashCode();
            return new Who(id, name, tx, signature == null ? "" : signature, key);
        }

        UUID idOrOffline() {
            return id != null ? id : UUIDUtil.createOfflinePlayerUUID(name.isEmpty() ? "?" : name);
        }
    }

    /** The skin to draw for {@code who}: the player list's, or a face found as above, the default one while it loads. */
    static ResourceLocation skin(Who who) {
        PlayerInfo info = listed(who);
        if (info != null) return info.getSkinLocation();
        Face f = face(who);
        ResourceLocation s = f == null ? null : f.skin;
        return s != null ? s : DefaultPlayerSkin.getDefaultSkin(who.idOrOffline());
    }

    /** Where {@code who}'s face comes from and whether it is there: "list", "textures ready", "account loading", ... (for tests). */
    static String describe(Who who) {
        if (listed(who) != null) return "list";
        Face f = FACES.get(who.key());
        if (f == null) return "not drawn";
        return f.source.name().toLowerCase(java.util.Locale.ROOT) + (f.skin != null ? " ready" : f.source == Source.NONE ? " default" : " loading");
    }

    @Nullable
    private static PlayerInfo listed(Who who) {
        ClientPacketListener c = Minecraft.getInstance().getConnection();
        if (c == null) return null;
        if (who.id() != null) return c.getPlayerInfo(who.id());
        if (who.name().isEmpty()) return null;
        PlayerInfo exact = c.getPlayerInfo(who.name());
        if (exact != null) return exact;
        for (PlayerInfo i : c.getOnlinePlayers()) if (who.name().equalsIgnoreCase(i.getProfile().getName())) return i;
        return null;
    }

    @Nullable
    private static Face face(Who who) {
        String key = who.key();
        Face f = FACES.get(key);
        if (f == null) {
            Source source = !who.textures().isEmpty() ? Source.TEXTURES
                    : who.id() != null && who.id().version() == 4 ? Source.ACCOUNT
                    : who.name().matches("[A-Za-z0-9_]{1,16}") ? Source.NAME : Source.NONE;
            f = new Face(source, who.idOrOffline());
            FACES.put(key, f);
        }
        if (f.skin == null && f.source != Source.NONE && f.tries < TRIES && (f.tries == 0 || Util.getMillis() - f.askedAt > AGAIN_MS)) ask(f, who);
        return f;
    }

    private static void ask(Face f, Who who) {
        long now = Util.getMillis();
        // the server's textures need no question to Mojang; an account or a name does: held to a few a minute
        if (f.source != Source.TEXTURES) {
            while (!ASKED.isEmpty() && now - ASKED.peekFirst() > 60_000L) ASKED.pollFirst();
            if (ASKED.size() >= ASKS_PER_MINUTE) return;
            ASKED.addLast(now);
            asked++;
        }
        f.tries++;
        f.askedAt = now;
        Minecraft mc = Minecraft.getInstance();
        switch (f.source) {
            case TEXTURES -> {
                GameProfile p = new GameProfile(f.id, who.name().isEmpty() ? null : who.name());
                p.getProperties().put("textures", new Property("textures", who.textures(), who.signature().isEmpty() ? null : who.signature()));
                register(mc, p, f);
            }
            case ACCOUNT -> register(mc, new GameProfile(f.id, who.name().isEmpty() ? null : who.name()), f);
            case NAME -> SkullBlockEntity.updateGameprofile(new GameProfile(null, who.name()), filled -> {
                // the game's own lookup by name (its profile cache, off the render thread); nothing more without an answer
                if (filled != null && filled.getProperties().containsKey("textures")) register(mc, filled, f);
            });
            default -> {
            }
        }
    }

    /** The game's skin manager: the textures checked and decoded off the render thread, the skin fetched or read from disk. */
    private static void register(Minecraft mc, GameProfile profile, Face f) {
        mc.getSkinManager().registerSkins(profile, (type, location, texture) -> {
            if (type == MinecraftProfileTexture.Type.SKIN) f.skin = location;
        }, true);
    }

    @Nullable
    private static UUID parse(String s) {
        if (s == null || s.length() != 36) return null;
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Forgets every face (a world left). */
    static void clear() {
        FACES.clear();
        ASKED.clear();
    }
}
