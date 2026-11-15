package net.camacraft.camafy.world;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.compat.ModPresence;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dimensions nobody may travel into, while they stay registered and loaded ({@code worlds.closedDimensions} in
 * camafy-common.toml, the {@code /dimensions} command). The owner (2026-10-24): "I want to disable ad astra earth orbit
 * when vs genesis is installed. it doesn't make sense for players to be able to go into that dimension."
 *
 * <ul>
 *   <li>An entry is a dimension as {@link Dimensions#matches} reads it (an id, {@code *} wildcards, {@code type:},
 *   {@code kind:}), optionally followed by {@code if <mod id>}: closed only while that mod is loaded. The default is
 *   empty: Ad Astra's Earth orbit, the owner's first example, is redirected to Genesis' space instead
 *   ({@link DimensionRedirects}), which comes first.</li>
 *   <li>Any travel into a closed dimension is refused (Forge's {@code EntityTravelToDimensionEvent}: portals, Ad Astra's
 *   rockets, {@code /execute in ... tp}, every mod that changes an entity's world the Forge way), and a player is told so,
 *   once in a few seconds. VS Genesis' ships don't land in one ({@code mixin.genesis.GenesisTravelMixin}: the whole travel
 *   is refused, so no rider is left behind).</li>
 *   <li>A player who logs in or respawns in a closed dimension is sent to the overworld's spawn.</li>
 *   <li>{@code /dimensions} (permission 2): {@code list} (every loaded world, open or closed and by which entry),
 *   {@code close <dimension>}, {@code open <dimension>}; both save the config at once.</li>
 * </ul>
 * Nothing is unregistered or deleted: a closed world keeps its chunks, entities and saves, and opening it again is
 * a command. Since 0.1.50.
 */
public final class ClosedDimensions {
    private static final Map<UUID, Long> TOLD = new ConcurrentHashMap<>();

    private ClosedDimensions() {
    }

    public static void init(IEventBus forge) {
        forge.addListener(EventPriority.HIGH, ClosedDimensions::onTravel);
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> sendOutIfClosed(e.getEntity()));
        forge.addListener((PlayerEvent.PlayerRespawnEvent e) -> sendOutIfClosed(e.getEntity()));
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> TOLD.remove(e.getEntity().getUUID()));
        forge.addListener((RegisterCommandsEvent e) -> register(e.getDispatcher()));
    }

    // ---- the API ------------------------------------------------------------------------------------------------

    /** Whether nobody may travel into this world. */
    public static boolean isClosed(Level level) {
        return isClosed(level.dimension(), level.dimensionTypeId());
    }

    public static boolean isClosed(ResourceKey<Level> dimension, @Nullable ResourceKey<DimensionType> type) {
        return closingEntry(dimension, type) != null;
    }

    /** The config entry that closes this world (as written), or null when it is open. */
    public static @Nullable String closingEntry(ResourceKey<Level> dimension, @Nullable ResourceKey<DimensionType> type) {
        // a redirected world sends its travellers on rather than turning them back
        if (DimensionRedirects.routeFor(dimension, type) != null) return null;
        for (String raw : CamafyConfig.closedDimensions()) {
            String pattern = active(raw);
            if (pattern != null && Dimensions.matches(dimension, type, List.of(pattern))) return raw;
        }
        return null;
    }

    /** The entry's dimension pattern when its condition holds ({@code if <mod id>}: that mod is loaded), else null. */
    static @Nullable String active(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String entry = raw.trim();
        int at = entry.toLowerCase(Locale.ROOT).indexOf(" if ");
        if (at < 0) return entry;
        String mod = entry.substring(at + 4).trim();
        return ModPresence.isLoaded(mod) ? entry.substring(0, at).trim() : null;
    }

    /** The entries of a list that aren't valid (the config's validator). */
    public static List<String> invalidEntries(List<? extends String> entries) {
        List<String> bad = new ArrayList<>();
        for (String raw : entries) {
            if (raw == null || raw.isBlank()) continue;
            String entry = raw.trim();
            int at = entry.toLowerCase(Locale.ROOT).indexOf(" if ");
            String pattern = at < 0 ? entry : entry.substring(0, at).trim();
            if (at >= 0 && ResourceLocation.tryParse(entry.substring(at + 4).trim()) == null) bad.add(raw);
            else if (!Dimensions.invalidEntries(List.of(pattern)).isEmpty()) bad.add(raw);
        }
        return bad;
    }

    // ---- refusing -------------------------------------------------------------------------------------------------

    private static void onTravel(EntityTravelToDimensionEvent e) {
        Entity entity = e.getEntity();
        if (entity.level().isClientSide()) return;
        MinecraftServer server = entity.getServer();
        ServerLevel target = server == null ? null : server.getLevel(e.getDimension());
        ResourceKey<DimensionType> type = target == null ? null : target.dimensionTypeId();
        if (!isClosed(e.getDimension(), type)) return;
        e.setCanceled(true);
        tell(entity, e.getDimension().location());
    }

    /**
     * A travel refused because {@code to} is closed: the player (or a player riding {@code entity}) is told, at most once
     * in five seconds. For VS Genesis' ships too.
     */
    public static void tell(Entity entity, ResourceLocation to) {
        List<ServerPlayer> players = new ArrayList<>();
        if (entity instanceof ServerPlayer p) players.add(p);
        for (Entity passenger : entity.getIndirectPassengers()) if (passenger instanceof ServerPlayer p) players.add(p);
        long now = System.currentTimeMillis();
        for (ServerPlayer p : players) {
            Long last = TOLD.get(p.getUUID());
            if (last != null && now - last < 5000) continue;
            TOLD.put(p.getUUID(), now);
            p.displayClientMessage(Component.translatableWithFallback("camafy.dimension.closed", "%s is closed", to.toString()), true);
        }
    }

    /** VS Genesis refused to bring a ship into a closed world: the players on and around it (16 blocks) are told. */
    public static void tellRiders(ServerLevel level, Object vsShip, ResourceLocation to) {
        try {
            long id = (long) vsShip.getClass().getMethod("getId").invoke(vsShip);
            net.minecraft.world.phys.AABB box = net.camacraft.camafy.compat.vs.ShipRef.of(level, id).worldAabb();
            if (box == null) return;
            for (ServerPlayer p : level.getEntitiesOfClass(ServerPlayer.class, box.inflate(16))) tell(p, to);
        } catch (ReflectiveOperationException | RuntimeException e) {
            // nobody told; the travel is refused all the same
        }
    }

    private static void sendOutIfClosed(net.minecraft.world.entity.player.Player player) {
        if (!(player instanceof ServerPlayer sp) || !isClosed(sp.level())) return;
        ServerLevel overworld = sp.server.overworld();
        if (isClosed(overworld)) return;
        ResourceLocation from = sp.level().dimension().location();
        BlockPos spawn = overworld.getSharedSpawnPos();
        int y = overworld.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, spawn.getX(), spawn.getZ());
        sp.teleportTo(overworld, spawn.getX() + 0.5, y, spawn.getZ() + 0.5, sp.getYRot(), sp.getXRot());
        sp.displayClientMessage(Component.translatableWithFallback("camafy.dimension.closedSentOut", "%s is closed: you were sent to spawn",
                from.toString()), false);
        Camafy.LOGGER.info("[Camafy] {} was in {}, which is closed (worlds.closedDimensions): sent to the overworld's spawn",
                sp.getGameProfile().getName(), from);
    }

    // ---- /dimensions ------------------------------------------------------------------------------------------------

    private static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("dimensions").requires(net.camacraft.camafy.permission.Permissions.require("camafy", "command.dimensions", 2))
                .then(Commands.literal("list").executes(ClosedDimensions::list))
                .then(Commands.literal("close").then(Commands.argument("dimension", ResourceLocationArgument.id())
                        .suggests((ctx, b) -> SharedSuggestionProvider.suggestResource(ctx.getSource().levels().stream().map(ResourceKey::location), b))
                        .executes(ctx -> change(ctx, true))))
                .then(Commands.literal("open").then(Commands.argument("dimension", ResourceLocationArgument.id())
                        .suggests((ctx, b) -> SharedSuggestionProvider.suggestResource(ctx.getSource().levels().stream().map(ResourceKey::location), b))
                        .executes(ctx -> change(ctx, false)))));
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        StringBuilder out = new StringBuilder("Worlds:");
        int closed = 0;
        for (ServerLevel level : ctx.getSource().getServer().getAllLevels()) {
            String entry = closingEntry(level.dimension(), level.dimensionTypeId());
            out.append("\n ").append(level.dimension().location()).append(entry == null ? ": open" : ": closed (" + entry + ")");
            if (entry != null) closed++;
        }
        out.append("\nworlds.closedDimensions: ").append(CamafyConfig.closedDimensions());
        ctx.getSource().sendSuccess(() -> Component.literal(out.toString()), false);
        return closed;
    }

    private static int change(CommandContext<CommandSourceStack> ctx, boolean close) {
        ResourceLocation id = ResourceLocationArgument.getId(ctx, "dimension");
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
        ServerLevel level = ctx.getSource().getServer().getLevel(key);
        ResourceKey<DimensionType> type = level == null ? null : level.dimensionTypeId();
        List<String> entries = new ArrayList<>(CamafyConfig.closedDimensions());
        if (close) {
            if (isClosed(key, type)) {
                ctx.getSource().sendFailure(Component.literal(id + " is already closed (" + closingEntry(key, type) + ")"));
                return 0;
            }
            entries.add(id.toString());
        } else {
            entries.removeIf(raw -> {
                String pattern = raw.trim();
                int at = pattern.toLowerCase(Locale.ROOT).indexOf(" if ");
                if (at >= 0) pattern = pattern.substring(0, at).trim();
                return pattern.equalsIgnoreCase(id.toString());
            });
        }
        CamafyConfig.setClosedDimensions(entries);
        String still = closingEntry(key, type);
        if (!close && still != null) {
            ctx.getSource().sendFailure(Component.literal(id + " is still closed by the entry \"" + still + "\" in worlds.closedDimensions"));
            return 0;
        }
        if (close && level != null) {
            for (ServerPlayer p : new ArrayList<>(level.players())) sendOutIfClosed(p);
        }
        ctx.getSource().sendSuccess(() -> Component.literal(id + (close ? " is closed" : " is open")), true);
        return 1;
    }
}
