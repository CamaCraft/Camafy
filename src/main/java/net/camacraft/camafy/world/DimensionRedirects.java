package net.camacraft.camafy.world;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.compat.genesis.Celestials;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.PortalInfo;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.ITeleporter;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Worlds whose travellers go somewhere else ({@code worlds.redirectedDimensions} in camafy-common.toml). The owner
 * (2026-10-24): "if someone goes to ad astra earth orbit, it would automatically put the player in the great unknown but
 * around earth".
 *
 * <ul>
 *   <li>An entry is {@code <from> -> <to>}, then optionally {@code near <body>} and {@code if <mod id>}: {@code from} as
 *   {@link Dimensions#matches} reads it, {@code to} a world's id, {@code body} a VS Genesis body ({@code near
 *   minecraft:overworld}: where Genesis puts a ship leaving Earth, {@code size + 20} blocks above its centre). The
 *   default sends Ad Astra's Earth orbit to Genesis' space round Earth while Genesis is loaded.</li>
 *   <li>Any travel into {@code from} the Forge way (Ad Astra's rockets, portals, {@code /execute in ... tp}) goes to
 *   {@code to} instead, the next server tick, with what rides it (put back on afterwards); a player who logs in in
 *   {@code from} is sent on. Arriving near a body counts as having left it ({@link Celestials#departure}), so its pull
 *   doesn't drag the traveller straight back down (Gravity Unbound's departure grace).</li>
 *   <li>A redirect comes before a {@link ClosedDimensions closed} world: a world both redirected and closed redirects.</li>
 * </ul>
 * Since 0.1.50.
 */
public final class DimensionRedirects {
    /** One entry: where from (a pattern), where to, near which body, and the mod it needs (or null). */
    public record Route(String from, ResourceLocation to, @Nullable ResourceLocation near, @Nullable String ifMod, String raw) {
        boolean active() {
            return ifMod == null || ModPresence.isLoaded(ifMod);
        }
    }

    /** Roots being sent this tick, so a rider's and its vehicle's travel events send them once. */
    private static final Set<UUID> SENDING = ConcurrentHashMap.newKeySet();

    private DimensionRedirects() {
    }

    public static void init(IEventBus forge) {
        forge.addListener(EventPriority.HIGHEST, DimensionRedirects::onTravel);
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) {
                Route r = routeFor(p.level().dimension(), p.level().dimensionTypeId());
                if (r != null) redirect(p, r);
            }
        });
    }

    // ---- the routes -------------------------------------------------------------------------------------------------

    /** The route that takes travellers bound for this world elsewhere, or null. */
    public static @Nullable Route routeFor(ResourceKey<Level> dimension, @Nullable ResourceKey<DimensionType> type) {
        for (String raw : CamafyConfig.redirectedDimensions()) {
            Route r = parse(raw);
            if (r != null && r.active() && Dimensions.matches(dimension, type, List.of(r.from()))) return r;
        }
        return null;
    }

    /** An entry read, or null when it doesn't read. */
    public static @Nullable Route parse(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String s = raw.trim();
        String lower = s.toLowerCase(Locale.ROOT);
        String ifMod = null;
        int at = lower.indexOf(" if ");
        if (at >= 0) {
            ifMod = s.substring(at + 4).trim();
            s = s.substring(0, at).trim();
            lower = s.toLowerCase(Locale.ROOT);
        }
        ResourceLocation near = null;
        at = lower.indexOf(" near ");
        if (at >= 0) {
            near = ResourceLocation.tryParse(s.substring(at + 6).trim());
            if (near == null) return null;
            s = s.substring(0, at).trim();
        }
        int arrow = s.indexOf("->");
        if (arrow < 0) return null;
        String from = s.substring(0, arrow).trim();
        ResourceLocation to = ResourceLocation.tryParse(s.substring(arrow + 2).trim());
        if (from.isEmpty() || to == null || !Dimensions.invalidEntries(List.of(from)).isEmpty()) return null;
        if (ifMod != null && ResourceLocation.tryParse(ifMod) == null) return null;
        return new Route(from, to, near, ifMod, raw);
    }

    // ---- sending ----------------------------------------------------------------------------------------------------

    private static void onTravel(EntityTravelToDimensionEvent e) {
        Entity entity = e.getEntity();
        MinecraftServer server = entity.getServer();
        if (entity.level().isClientSide() || server == null) return;
        ServerLevel target = server.getLevel(e.getDimension());
        Route r = routeFor(e.getDimension(), target == null ? null : target.dimensionTypeId());
        if (r == null) return;
        e.setCanceled(true);
        redirect(entity, r);
    }

    /** Sends {@code entity} (with what it rides and what rides it) along {@code route}, the next server tick. */
    public static void redirect(Entity entity, Route route) {
        MinecraftServer server = entity.getServer();
        if (server == null) return;
        Entity root = entity.getRootVehicle();
        if (!SENDING.add(root.getUUID())) return;
        server.execute(() -> {
            try {
                ServerLevel to = server.getLevel(ResourceKey.create(Registries.DIMENSION, route.to()));
                if (to == null) {
                    Camafy.LOGGER.warn("[Camafy] {} can't be redirected to {}: no such world (worlds.redirectedDimensions \"{}\")",
                            root, route.to(), route.raw());
                    return;
                }
                Vec3 at = arrival(to, route.near());
                if (route.near() != null) {
                    Celestials.noteEntityDeparture(root, route.near(), to.getGameTime());
                    for (Entity p : root.getIndirectPassengers()) Celestials.noteEntityDeparture(p, route.near(), to.getGameTime());
                }
                send(root, to, at);
                Camafy.LOGGER.info("[Camafy] {} sent to {} at {} instead (worlds.redirectedDimensions \"{}\")", root.getName().getString(),
                        route.to(), BlockPos.containing(at), route.raw());
            } finally {
                SENDING.remove(root.getUUID());
            }
        });
    }

    /** Where a route's travellers arrive: above the body Genesis puts a ship leaving it at, else the world's spawn. */
    private static Vec3 arrival(ServerLevel to, @Nullable ResourceLocation near) {
        if (near != null) {
            Celestials.Body body = Celestials.body(to, near);
            if (body != null) return body.position().add(0, body.size() + 20, 0);
        }
        BlockPos spawn = to.getSharedSpawnPos();
        return new Vec3(spawn.getX() + 0.5, to.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, spawn.getX(), spawn.getZ()), spawn.getZ() + 0.5);
    }

    /**
     * Moves {@code root} and everything riding it to {@code at} in {@code to}, at rest, and puts the riders back on their
     * mounts the tick after (they can only remount in the same world). For Camafy's own travel (redirects, landing on a
     * body from space).
     */
    public static void send(Entity root, ServerLevel to, Vec3 at) {
        send(root, to, at, Vec3.ZERO);
    }

    /**
     * {@link #send(Entity, ServerLevel, Vec3)} with {@code motion} (blocks a tick) given to everything moved; a player is sent
     * it, since its client moves it.
     */
    public static void send(Entity root, ServerLevel to, Vec3 at, Vec3 motion) {
        Map<Entity, Entity> rides = new LinkedHashMap<>();
        for (Entity p : root.getIndirectPassengers()) rides.put(p, p.getVehicle());
        for (Entity p : rides.keySet()) p.stopRiding();
        Map<Entity, Entity> moved = new LinkedHashMap<>();
        moved.put(root, move(root, to, at));
        for (Entity p : rides.keySet()) moved.put(p, move(p, to, at));
        if (motion.lengthSqr() > 0) {
            for (Entity e : moved.values()) {
                if (e == null) continue;
                e.setDeltaMovement(motion);
                e.hurtMarked = true;
                if (e instanceof ServerPlayer p) p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(p));
            }
        }
        if (rides.isEmpty() || to.getServer() == null) return;
        to.getServer().execute(() -> rides.forEach((rider, mount) -> {
            Entity r = moved.get(rider), m = moved.get(mount);
            if (r != null && m != null && r.isAlive() && m.isAlive() && r.level() == m.level()) r.startRiding(m, true);
        }));
    }

    private static @Nullable Entity move(Entity e, ServerLevel to, Vec3 at) {
        e.setDeltaMovement(Vec3.ZERO);
        if (e instanceof ServerPlayer p) {
            p.teleportTo(to, at.x, at.y, at.z, p.getYRot(), p.getXRot());
            return p;
        }
        if (e.level() == to) {
            e.teleportTo(at.x, at.y, at.z);
            return e;
        }
        return e.changeDimension(to, new ITeleporter() {
            @Override
            public PortalInfo getPortalInfo(Entity entity, ServerLevel destWorld, Function<ServerLevel, PortalInfo> defaultPortalInfo) {
                return new PortalInfo(at, Vec3.ZERO, entity.getYRot(), entity.getXRot());
            }

            @Override
            public boolean isVanilla() {
                return false;
            }

            @Override
            public boolean playTeleportSound(ServerPlayer player, ServerLevel sourceWorld, ServerLevel destWorld) {
                return false;
            }
        });
    }

    /** The entries of a list that don't read (the config's validator). */
    public static List<String> invalidEntries(List<? extends String> entries) {
        List<String> bad = new ArrayList<>();
        for (String raw : entries) if (raw != null && !raw.isBlank() && parse(raw) == null) bad.add(raw);
        return bad;
    }
}
