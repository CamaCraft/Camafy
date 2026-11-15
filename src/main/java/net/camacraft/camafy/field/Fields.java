package net.camacraft.camafy.field;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Fields on a server: areas shown to players as an animated wall (the shrinking zone of a last-one-standing game, a
 * safe area, a capture area), drawn by the client ({@code client.field}) over the optional channel
 * {@code camafy:field}. A host builds a {@link Field} and shows it to players, or to everyone in a world; moves it (the
 * client animates the move by itself: one message per change, none per tick); hides it; asks what a player has.
 *
 * <ul>
 *   <li>{@link #show(ServerPlayer, Field)} and {@link #show(Collection, Field)}: to players. Each player keeps it until it
 *       is hidden or they log out; it is drawn while they are in its world.</li>
 *   <li>{@link #showInWorld}: to everyone in a world, now and whoever enters it later, until it is hidden or the
 *       world unloads.</li>
 *   <li>{@link #move(ServerPlayer, String, Field.Shape, double, double)}, {@link #moveInWorld}: from where it is now to
 *       a shape, after a wait, over some seconds.</li>
 *   <li>{@link #hide(ServerPlayer, String)}, {@link #hideInWorld}, {@link #hideAll}.</li>
 *   <li>{@link #get}, {@link #list(ServerPlayer)}, {@link #listInWorld}.</li>
 * </ul>
 *
 * <p>A field does nothing to the world: no collision, no damage. Whether a player is inside it is
 * {@link Field#contains} (or {@link #contains(ServerPlayer, String)}), and what follows is the host's to decide.
 *
 * <p>Nothing is sent to a client without the channel ({@link #has}), and nothing at all with the switch off
 * ({@code [fields] enabled} in camafy-common.toml, {@code -Dcamafy.fields=false}); the calls then answer false or 0 and
 * keep nothing. Server thread only.
 *
 * @since 0.1.100
 */
public final class Fields {
    /** What each player was shown: player, then field id. */
    private static final Map<UUID, LinkedHashMap<String, Field>> PLAYERS = new HashMap<>();
    /** What everyone in a world is shown: world id, then field id. */
    private static final Map<String, LinkedHashMap<String, Field>> WORLDS = new HashMap<>();
    /** Players whose client may hold a field (sent one since they logged in). */
    private static final java.util.Set<UUID> HOLDING = new java.util.HashSet<>();
    private static long sent;
    private static boolean registered;

    private Fields() {}

    /** Called once from Camafy's mod constructor. */
    public static synchronized void init(IEventBus forge) {
        if (registered) return;
        registered = true;
        FieldNet.init();
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) {
                HOLDING.remove(p.getUUID());   // a client clears its fields as it logs in
                resync(p);
            }
        });
        forge.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) resync(p);
        });
        forge.addListener((PlayerEvent.PlayerRespawnEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) resync(p);
        });
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            PLAYERS.remove(e.getEntity().getUUID());
            HOLDING.remove(e.getEntity().getUUID());
        });
        forge.addListener((LevelEvent.Unload e) -> {
            if (e.getLevel() instanceof ServerLevel level) WORLDS.remove(level.dimension().location().toString());
        });
        forge.addListener((ServerStoppedEvent e) -> {
            PLAYERS.clear();
            WORLDS.clear();
            HOLDING.clear();
        });
    }

    /** Whether fields are on ({@code [fields] enabled}, {@code -Dcamafy.fields}). */
    public static boolean enabled() {
        return FieldConfig.enabled();
    }

    /** Whether a player's client is sent fields: the switch on and the channel there. False for a fake player. */
    public static boolean has(@Nullable ServerPlayer player) {
        return player != null && enabled() && FieldNet.NET.hasChannel(player);
    }

    // ------------------------------------------------------------------ to players

    /** Shows a field to a player, or puts it in place of the one of the same id. False when it was not sent. */
    public static boolean show(ServerPlayer player, Field field) {
        if (!has(player) || field.id().isEmpty()) return false;
        LinkedHashMap<String, Field> own = PLAYERS.computeIfAbsent(player.getUUID(), k -> new LinkedHashMap<>());
        if (!own.containsKey(field.id()) && own.size() >= FieldNet.MAX_FIELDS) {
            LogOnce.warn(Camafy.LOGGER, "fields-full-" + player.getUUID(),
                    "[camafy] fields: {} already has {} fields; {} is not shown", player.getGameProfile().getName(), FieldNet.MAX_FIELDS, field.id());
            return false;
        }
        own.put(field.id(), field);
        send(player, new FieldNet.Show(field));
        return true;
    }

    /** Shows a field to each of these players; how many it was sent to. */
    public static int show(Collection<ServerPlayer> players, Field field) {
        int n = 0;
        for (ServerPlayer p : players) if (show(p, field)) n++;
        return n;
    }

    /** Takes a field away from a player. False when the player did not have it. */
    public static boolean hide(ServerPlayer player, String id) {
        LinkedHashMap<String, Field> own = PLAYERS.get(player.getUUID());
        if (own == null || own.remove(id) == null) return false;
        if (own.isEmpty()) PLAYERS.remove(player.getUUID());
        if (has(player)) {
            Field world = world(player.serverLevel()).get(id);
            send(player, world != null ? new FieldNet.Show(world) : new FieldNet.Hide(id));
        }
        return true;
    }

    public static int hide(Collection<ServerPlayer> players, String id) {
        int n = 0;
        for (ServerPlayer p : players) if (hide(p, id)) n++;
        return n;
    }

    /** Takes every field shown to this player alone away (those of their world stay). */
    public static void hideAll(ServerPlayer player) {
        LinkedHashMap<String, Field> own = PLAYERS.remove(player.getUUID());
        if (own != null && !own.isEmpty()) resync(player);
    }

    /**
     * Moves a player's field from where it is now to {@code to}: after {@code waitSeconds}, over {@code seconds}
     * (both 0: it is put there at once). False when the player has no such field.
     */
    public static boolean move(ServerPlayer player, String id, Field.Shape to, double waitSeconds, double seconds) {
        LinkedHashMap<String, Field> own = PLAYERS.get(player.getUUID());
        Field field = own == null ? null : own.get(id);
        if (field == null) return false;
        return show(player, field.movedTo(to, gameTime(field), ticks(waitSeconds), ticks(seconds)));
    }

    public static int move(Collection<ServerPlayer> players, String id, Field.Shape to, double waitSeconds, double seconds) {
        int n = 0;
        for (ServerPlayer p : players) if (move(p, id, to, waitSeconds, seconds)) n++;
        return n;
    }

    // ------------------------------------------------------------------ to a world

    /**
     * Shows a field to everyone in a world, and to whoever enters it while it is shown; the field's dimension becomes
     * that world's. How many players it was sent to now.
     */
    public static int showInWorld(ServerLevel level, Field field) {
        if (!enabled() || field.id().isEmpty()) return 0;
        String dim = level.dimension().location().toString();
        Field placed = field.dimension().equals(dim) ? field
                : new Field(field.id(), dim, field.shape(), field.minY(), field.maxY(), field.color(), field.tintColor(),
                field.tintStrength(), field.tintInside(), field.style(), field.move());
        LinkedHashMap<String, Field> fields = WORLDS.computeIfAbsent(dim, k -> new LinkedHashMap<>());
        if (!fields.containsKey(placed.id()) && fields.size() >= FieldNet.MAX_FIELDS) return 0;
        fields.put(placed.id(), placed);
        int n = 0;
        for (ServerPlayer p : level.players()) {
            if (!has(p)) continue;
            // a field the player was shown alone under the same id stays theirs
            LinkedHashMap<String, Field> own = PLAYERS.get(p.getUUID());
            if (own != null && own.containsKey(placed.id())) continue;
            send(p, new FieldNet.Show(placed));
            n++;
        }
        return n;
    }

    public static boolean hideInWorld(ServerLevel level, String id) {
        LinkedHashMap<String, Field> fields = WORLDS.get(level.dimension().location().toString());
        if (fields == null || fields.remove(id) == null) return false;
        for (ServerPlayer p : level.players()) {
            LinkedHashMap<String, Field> own = PLAYERS.get(p.getUUID());
            if (own != null && own.containsKey(id)) continue;
            if (has(p)) send(p, new FieldNet.Hide(id));
        }
        return true;
    }

    public static boolean moveInWorld(ServerLevel level, String id, Field.Shape to, double waitSeconds, double seconds) {
        Field field = world(level).get(id);
        if (field == null) return false;
        showInWorld(level, field.movedTo(to, level.getGameTime(), ticks(waitSeconds), ticks(seconds)));
        return true;
    }

    // ------------------------------------------------------------------ asking

    /** A field as a player has it: their own, else their world's. */
    public static Optional<Field> get(ServerPlayer player, String id) {
        LinkedHashMap<String, Field> own = PLAYERS.get(player.getUUID());
        Field field = own == null ? null : own.get(id);
        if (field == null) field = world(player.serverLevel()).get(id);
        return Optional.ofNullable(field);
    }

    public static Optional<Field> getInWorld(ServerLevel level, String id) {
        return Optional.ofNullable(world(level).get(id));
    }

    /** Every field a player has now: their own and their world's (their own first; one id once). */
    public static List<Field> list(ServerPlayer player) {
        LinkedHashMap<String, Field> all = new LinkedHashMap<>();
        LinkedHashMap<String, Field> own = PLAYERS.get(player.getUUID());
        if (own != null) all.putAll(own);
        for (Map.Entry<String, Field> e : world(player.serverLevel()).entrySet()) all.putIfAbsent(e.getKey(), e.getValue());
        return new ArrayList<>(all.values());
    }

    public static List<Field> listInWorld(ServerLevel level) {
        return new ArrayList<>(world(level).values());
    }

    /** Whether the player stands inside their field of that id now (false when they have none). */
    public static boolean contains(ServerPlayer player, String id) {
        Optional<Field> field = get(player, id);
        return field.isPresent() && field.get().contains(player.getX(), player.getY(), player.getZ(), gameTime(field.get()));
    }

    /** How many messages fields have sent since the server started (for tests). */
    public static long sent() {
        return sent;
    }

    // ------------------------------------------------------------------ inside

    /** The game time of a field's world, which the clients in it count by too. */
    public static long gameTime(Field field) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return 0L;
        ResourceLocation id = ResourceLocation.tryParse(field.dimension());
        ServerLevel level = id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
        if (level == null) level = server.getLevel(Level.OVERWORLD);
        return level == null ? 0L : level.getGameTime();
    }

    private static int ticks(double seconds) {
        if (!Double.isFinite(seconds) || seconds <= 0) return 0;
        return (int) Math.min(Integer.MAX_VALUE / 2, Math.round(seconds * 20.0));
    }

    private static Map<String, Field> world(ServerLevel level) {
        Map<String, Field> fields = WORLDS.get(level.dimension().location().toString());
        return fields == null ? Map.of() : fields;
    }

    /** The whole set again: at log-in, on a change of world, after a respawn. */
    private static void resync(ServerPlayer player) {
        if (!has(player)) return;
        List<Field> fields = list(player);
        if (fields.isEmpty() && !HOLDING.contains(player.getUUID())) return;   // nothing held, nothing to give
        send(player, new FieldNet.Replace(fields.size() > FieldNet.MAX_FIELDS ? fields.subList(0, FieldNet.MAX_FIELDS) : fields));
    }

    private static void send(ServerPlayer player, Object message) {
        FieldNet.NET.toPlayer(player, message);
        HOLDING.add(player.getUUID());
        sent++;
    }
}
