package net.camacraft.camafy.clientmods;

import net.camacraft.camafy.Camafy;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.forgespi.language.IModInfo;
import net.minecraftforge.network.ConnectionData;
import net.minecraftforge.network.NetworkHooks;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Mods a server demands of every joining client, mods it refuses, and True Darkness held the same on all of them
 * ({@code [clientMods]} and {@code [darkness]} in camafy-common.toml; 0.1.74, the refusals and the log 0.1.77). Forge's
 * login handshake gives the server the list of mods each client runs ({@link ConnectionData#getModList()}), so a
 * client-only mod the server can't run itself (True Darkness crashes a dedicated server at construction) can still be
 * required, a mod the server never wants ({@code clientMods.forbidden}, globs) refused, and with
 * {@code clientMods.allowedOnly} every mod beyond the server's own, the required ones and {@code clientMods.allowed}
 * refused. A refused player is disconnected right after login with the matching message, and the attempt goes to
 * {@link RefusalLog} ({@code logs/camafy-refused-clients.log}, {@code /clientmods refused}, a line to online
 * operators). A client that has True Darkness is then sent the server's settings for it on {@code camafy:darkness}
 * ({@link DarknessSync}), which its Camafy keeps in force while connected. The handshake list is what the client says
 * it runs: a modified client can lie, so this stops mods left out or dropped openly into the pack, not a determined
 * cheat; and a shader pack replaces the lightmap True Darkness darkens, so it is complete only where shaders are
 * controlled too. The integrated server's own player is never refused.
 */
public final class ClientMods {
    private static @Nullable List<String> serverMods;

    private ClientMods() {
    }

    /** Why a client was refused, and the mod ids behind it. */
    public record Refusal(Reason reason, List<String> mods) {
        public enum Reason {
            /** Required mods the client lacks. */
            MISSING,
            /** Forbidden mods the client has. */
            FORBIDDEN,
            /** Mods the client has that the server doesn't allow (allowedOnly). */
            NOT_ALLOWED;

            public String key() {
                return name().toLowerCase(Locale.ROOT).replace('_', ' ');
            }
        }
    }

    public static void init(IEventBus forge) {
        DarknessSync.init();
        forge.addListener((RegisterCommandsEvent e) -> ClientModsCommand.register(e.getDispatcher()));
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (!(e.getEntity() instanceof ServerPlayer p) || !ClientModsConfig.enabled()) return;
            List<String> mods = clientMods(p);
            if (mods == null) return; // no Forge handshake on this connection: nothing to check
            MinecraftServer server = p.getServer();
            boolean host = server != null && server.isSingleplayerOwner(p.getGameProfile());
            Refusal refusal = host ? null : check(mods, required(), ClientModsConfig.forbidden(),
                    ClientModsConfig.allowedOnly(), serverMods(), ClientModsConfig.allowed());
            if (refusal != null) {
                Camafy.LOGGER.info("[Camafy] {} refused ({}): {}", p.getGameProfile().getName(), refusal.reason().key(), refusal.mods());
                RefusalLog.record(server, p, refusal, mods);
                p.connection.disconnect(refusal(refusal));
                return;
            }
            if (ClientModsConfig.darknessEnforceSettings() && mods.contains(DarknessSync.MOD_ID)) DarknessSync.send(p);
        });
    }

    /**
     * The mod ids a player's client reported in Forge's login handshake, or null when the connection carries no
     * handshake data (a connection Forge never negotiated). Ids alone: a client's reply carries no versions, and the
     * server's {@link ConnectionData#getModData()} holds empty strings for them.
     */
    public static @Nullable List<String> clientMods(ServerPlayer player) {
        if (player.connection == null) return null;
        Connection connection = player.connection.connection;
        if (connection == null) return null;
        ConnectionData data = NetworkHooks.getConnectionData(connection);
        return data == null ? null : data.getModList();
    }

    /** The mod ids every client must have: {@code clientMods.required} plus True Darkness when {@code darkness.required}. */
    public static List<String> required() {
        List<String> out = ids(ClientModsConfig.required());
        if (ClientModsConfig.darknessRequired() && !out.contains(DarknessSync.MOD_ID)) out.add(DarknessSync.MOD_ID);
        return out;
    }

    /** The ids this server runs itself (always allowed), read once. */
    public static List<String> serverMods() {
        if (serverMods == null) {
            List<String> out = new ArrayList<>();
            for (IModInfo mod : ModList.get().getMods()) out.add(mod.getModId().toLowerCase(Locale.ROOT));
            serverMods = Collections.unmodifiableList(out);
        }
        return serverMods;
    }

    /**
     * The first rule a client's mod list breaks, or null when it may join: required mods it lacks, then forbidden mods
     * it has, then (with {@code allowedOnly}) mods beyond the server's own, the required ones and the allowed patterns.
     * {@code forbidden} and {@code allowed} are globs ({@code *} and {@code ?}), compared in lower case.
     */
    public static @Nullable Refusal check(Collection<String> clientMods, Collection<String> required,
                                          Collection<? extends String> forbidden, boolean allowedOnly,
                                          Collection<String> serverMods, Collection<? extends String> allowed) {
        List<String> missing = missing(clientMods, required);
        if (!missing.isEmpty()) return new Refusal(Refusal.Reason.MISSING, missing);
        List<String> has = matching(clientMods, forbidden);
        if (!has.isEmpty()) return new Refusal(Refusal.Reason.FORBIDDEN, has);
        if (allowedOnly) {
            List<String> extra = notAllowed(clientMods, required, serverMods, allowed);
            if (!extra.isEmpty()) return new Refusal(Refusal.Reason.NOT_ALLOWED, extra);
        }
        return null;
    }

    /** The required mod ids a client's list lacks, in the required order. */
    public static List<String> missing(Collection<String> clientMods, Collection<String> required) {
        List<String> out = new ArrayList<>();
        for (String id : required) {
            if (!clientMods.contains(id) && !out.contains(id)) out.add(id);
        }
        return out;
    }

    /** The client's mod ids that match any of the patterns, in the client's order. */
    public static List<String> matching(Collection<String> clientMods, Collection<? extends String> patterns) {
        List<Pattern> compiled = compile(patterns);
        List<String> out = new ArrayList<>();
        for (String id : clientMods) {
            String lower = id.toLowerCase(Locale.ROOT);
            if (matchesAny(lower, compiled) && !out.contains(lower)) out.add(lower);
        }
        return out;
    }

    /** The client's mod ids that are neither the server's, nor required, nor allowed by pattern, in the client's order. */
    public static List<String> notAllowed(Collection<String> clientMods, Collection<String> required,
                                          Collection<String> serverMods, Collection<? extends String> allowed) {
        List<Pattern> compiled = compile(allowed);
        List<String> out = new ArrayList<>();
        for (String id : clientMods) {
            String lower = id.toLowerCase(Locale.ROOT);
            if (serverMods.contains(lower) || required.contains(lower) || matchesAny(lower, compiled) || out.contains(lower)) continue;
            out.add(lower);
        }
        return out;
    }

    /** The message a refused player sees. */
    public static Component refusal(Refusal refusal) {
        String template = switch (refusal.reason()) {
            case MISSING -> ClientModsConfig.refusedMessage();
            case FORBIDDEN -> ClientModsConfig.refusedForbiddenMessage();
            case NOT_ALLOWED -> ClientModsConfig.refusedNotAllowedMessage();
        };
        return Component.literal(template.replace("{mods}", String.join(", ", refusal.mods())));
    }

    /** The message for required mods a client lacks (0.1.74's form). */
    public static Component refusal(List<String> missing) {
        return refusal(new Refusal(Refusal.Reason.MISSING, missing));
    }

    // ---- patterns ----------------------------------------------------------------------------------------------

    private static List<String> ids(Collection<? extends String> entries) {
        List<String> out = new ArrayList<>();
        for (String id : entries) {
            String trimmed = id.trim().toLowerCase(Locale.ROOT);
            if (!trimmed.isEmpty() && !out.contains(trimmed)) out.add(trimmed);
        }
        return out;
    }

    /** Globs to patterns: {@code *} any run, {@code ?} one character, everything else literal; lower case. */
    static List<Pattern> compile(Collection<? extends String> globs) {
        List<Pattern> out = new ArrayList<>();
        for (String glob : ids(globs)) {
            StringBuilder regex = new StringBuilder();
            for (int i = 0; i < glob.length(); i++) {
                char c = glob.charAt(i);
                if (c == '*') regex.append(".*");
                else if (c == '?') regex.append('.');
                else regex.append(Pattern.quote(String.valueOf(c)));
            }
            out.add(Pattern.compile(regex.toString()));
        }
        return out;
    }

    private static boolean matchesAny(String id, List<Pattern> patterns) {
        for (Pattern p : patterns) {
            if (p.matcher(id).matches()) return true;
        }
        return false;
    }
}
