package net.camacraft.camafy.client.skin;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftSessionService;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.CamafyClientConfig;
import net.camacraft.camafy.mixin.client.skin.MinecraftProfilePropertiesAccessor;
import net.camacraft.camafy.mixin.client.skin.PlayerInfoTexturesAccessor;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Asks Mojang again for a skin whose lookup failed ({@code render.retrySkinLookups} in camafy-client.toml, on;
 * {@code -Dcamafy.retrySkinLookups=false} turns it off, read live).
 *
 * <p>The owner (2026-10-31, main pack): "Something has caused my skin to not show up in the main pack." Their log:
 * thirteen seconds after the world opened, "Couldn't look up profile properties for GameProfile[LunarCama]",
 * {@code AuthenticationUnavailableException: Cannot contact authentication server}, caused by a
 * {@code SocketTimeoutException: Read timed out}: Mojang's session server didn't answer within authlib's 15 s, once
 * (the only such failure in the last ten sessions of either pack). Vanilla asks for a player's skin once: the entry's
 * {@code pendingTextures} flag is set when {@code PlayerInfo.registerTextures} first runs and never cleared, the
 * lookup's callback never comes when the lookup failed, and nothing asks again, so one 15 s hiccup at world load
 * costs the whole session's skin. For the client's own profile vanilla goes through {@code Minecraft.getProfileProperties},
 * which fills its map once through authlib's <em>insecure</em> lookup, a six-hour cache that keeps a failed answer
 * (the loader returns the profile unfilled and the cache stores that), so even a second {@code registerSkins} would
 * get the cached failure.</p>
 *
 * <p>Once a second every entry of the connection is looked at. One whose textures were asked for and have come
 * neither as texture locations nor as a {@code textures} property on its profile is a failed lookup: a lookup that
 * worked fills the profile's properties in place (authlib's {@code fillGameProfile} does {@code putAll} on the profile
 * it was given, and for the client's own profile vanilla copies its answered properties onto the entry's profile),
 * and a Mojang profile always carries a {@code textures} property, even for an account with the default skin, so
 * "properties still empty" tells a failure from a skinless account; an offline profile Mojang doesn't know stays empty
 * too and gets the same three tries, three requests in all. Such an entry is asked again 20 s after it was first seen
 * failed, then 60 s later, then 180 s later, three tries at most (Mojang rates one profile lookup a minute). For
 * another player the entry's flag is cleared and vanilla's own {@code registerTextures} runs the lookup again the
 * next time the player is drawn (that path asks Mojang directly, uncached). For the client's own profile the lookup
 * is made here, directly and uncached ({@code fillProfileProperties(copy, true)}, off the render thread), its
 * properties put into the client's own map on the render thread, and the flag cleared: vanilla then finds the
 * properties filled and decodes the skin without another request. Nothing is touched for an entry whose textures came.</p>
 *
 * @since 0.1.68
 */
public final class SkinLookupRetries {
    /** Waits before each try, in milliseconds: 20 s, then 60 s, then 180 s. */
    private static final long[] WAITS_MS = {20_000L, 60_000L, 180_000L};
    private static final String TEXTURES = "textures";

    private static final Map<UUID, Failed> FAILED = new HashMap<>();
    private static int tick;
    /** Lookups asked again this session (for tests). */
    public static volatile int retries;

    private SkinLookupRetries() {}

    public static void init(IEventBus forgeBus) {
        forgeBus.addListener((TickEvent.ClientTickEvent event) -> {
            if (event.phase == TickEvent.Phase.END && ++tick % 20 == 0) tick();
        });
        forgeBus.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> FAILED.clear());
    }

    private static void tick() {
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener connection = mc.getConnection();
        if (connection == null) {
            FAILED.clear();
            return;
        }
        if (!CamafyClientConfig.retrySkinLookups()) return;
        long now = Util.getMillis();
        for (PlayerInfo info : connection.getOnlinePlayers()) {
            UUID id = info.getProfile().getId();
            if (id == null) continue;
            if (!failed(info)) {
                FAILED.remove(id);
                continue;
            }
            Failed failed = FAILED.computeIfAbsent(id, k -> new Failed(now));
            if (failed.tries >= WAITS_MS.length || failed.inFlight || now < failed.nextTry) continue;
            failed.tries++;
            failed.nextTry = failed.tries < WAITS_MS.length ? now + WAITS_MS[failed.tries] : Long.MAX_VALUE;
            Camafy.LOGGER.info("[camafy] asking Mojang again for {}'s skin (try {})", info.getProfile().getName(), failed.tries);
            retries++;
            if (id.equals(mc.getUser().getGameProfile().getId())) retryOwn(mc, failed);
            else askAgain(info);
        }
        FAILED.keySet().removeIf(id -> connection.getPlayerInfo(id) == null);
    }

    /** Whether the entry's skin was asked for and the lookup brought nothing: no texture and no textures property. */
    private static boolean failed(PlayerInfo info) {
        PlayerInfoTexturesAccessor access = (PlayerInfoTexturesAccessor) info;
        if (!access.camafy$pendingTextures()) return false;
        if (!access.camafy$textureLocations().isEmpty()) return false;
        return !info.getProfile().getProperties().containsKey(TEXTURES);
    }

    /** Clears the entry's flag; vanilla's registerTextures asks Mojang again the next time the player is drawn. */
    private static void askAgain(PlayerInfo info) {
        synchronized (info) {
            ((PlayerInfoTexturesAccessor) info).camafy$setPendingTextures(false);
        }
    }

    /**
     * The client's own profile: a direct, uncached lookup off the render thread; on an answer with textures the
     * properties go into the client's own map and the entry is asked to register its textures again (vanilla then
     * finds them filled and makes no request).
     */
    private static void retryOwn(Minecraft mc, Failed failed) {
        GameProfile own = mc.getUser().getGameProfile();
        GameProfile copy = new GameProfile(own.getId(), own.getName());
        MinecraftSessionService sessions = mc.getMinecraftSessionService();
        failed.inFlight = true;
        Util.backgroundExecutor().execute(() -> {
            GameProfile answer;
            try {
                answer = sessions.fillProfileProperties(copy, true);
            } catch (RuntimeException e) {
                Camafy.LOGGER.warn("[camafy] the skin lookup for {} threw", own.getName(), e);
                answer = copy;
            }
            GameProfile filled = answer;
            mc.execute(() -> {
                failed.inFlight = false;
                if (!filled.getProperties().containsKey(TEXTURES)) return;
                ((MinecraftProfilePropertiesAccessor) mc).camafy$profileProperties().putAll(filled.getProperties());
                ClientPacketListener connection = mc.getConnection();
                PlayerInfo current = connection == null ? null : connection.getPlayerInfo(own.getId());
                if (current != null) askAgain(current);
                Camafy.LOGGER.info("[camafy] {}'s skin arrived on the retry", own.getName());
            });
        });
    }

    private static final class Failed {
        int tries;
        long nextTry;
        boolean inFlight;

        Failed(long now) {
            nextTry = now + WAITS_MS[0];
        }
    }
}
