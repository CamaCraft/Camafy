package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityMountEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Furniture entities that stay on Valkyrien Skies ships (patch {@code ship_cushions}, 0.1.146): Vanilla Backport's cushions,
 * and any other entity type in {@code #camafy:ship_furniture}, are kept in the shipyard with the ship's blocks, as Valkyrien
 * Skies keeps item frames, paintings, armour stands, leash knots and Create's seats.
 *
 * <p><b>Why:</b> VS sends an entity added in the shipyard out into the world, at the place the ship shows it, unless its
 * type is paired with VS's shipyard handler (VS's own {@code data/<namespace>/vs_entities/<path>.json} entries,
 * {@code {"handler": "valkyrienskies:shipyard"}}; seats and projectiles are found by name). Vanilla Backport's cushion
 * ({@code minecraft:cushion}) has no entry, so a cushion put on a deck became an entity of the world floating over the
 * ship: every 100 ticks it asks whether a block holds it up, read the world under it (air) and dropped as an item; VS
 * carries a world entity with a moving ship only for 25 ticks after it last stood on it and then pushes it, and a cushion
 * breaks when pushed; nothing of it went into the garage's schematic or along on a ship's travel between worlds. Kept in the
 * shipyard, the cushion sits on its block, is drawn and moved with the ship, carries its rider through VS's seat handling
 * (a player seated on it is placed where the ship shows the seat), is saved in the ship's chunks, goes into VMod's
 * schematic with the ship, and VS Genesis takes it along with the ship between a planet and space.
 *
 * <p><b>How:</b> once the server's tags are loaded (start and {@code /reload}), each type in the tag is paired with VS's
 * shipyard handler, as VS pairs its own data entries ({@code impl.ShipFurnitureVs}); VS sends the pairings to every
 * client as it joins. A ship assembled from blocks a cushion rests on (VS's assembler: Clockwork's bearings and infuser,
 * VS's own assembler items, Zero Point Labs' launch button; a ship split in two too) takes the cushion along onto the new
 * ship's block. VS Genesis takes the cushion between a planet and space unturned (its facing is the ship's), and a rider
 * Genesis unseats because the ship arrives after the seat is seated again once it has. Nothing runs per tick while no rider
 * waits for its ship.
 */
public final class ShipFurniture {
    public static final String PATCH = "ship_cushions";
    /** Entity types kept in the shipyard of the ship they are put on. */
    public static final TagKey<EntityType<?>> TAG = TagKey.create(Registries.ENTITY_TYPE, new ResourceLocation(Camafy.MODID, "ship_furniture"));

    private static volatile boolean listening;

    private ShipFurniture() {}

    /** The server's tags loaded: the tag's types handed to VS's shipyard handler. */
    public static void onTagsUpdated(TagsUpdatedEvent event) {
        if (event.getUpdateCause() != TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) return;
        if (!Patches.isOn(PATCH) || !Ships.available()) return;
        List<EntityType<?>> types = new ArrayList<>();
        for (Holder<EntityType<?>> holder : BuiltInRegistries.ENTITY_TYPE.getTagOrEmpty(TAG)) types.add(holder.value());
        if (types.isEmpty()) return;
        try {
            List<String> kept = net.camacraft.camafy.compat.vs.impl.ShipFurnitureVs.keepInShipyard(types);
            if (!listening) {
                net.camacraft.camafy.compat.vs.impl.ShipFurnitureVs.followAssembly();
                listening = true;
            }
            Camafy.LOGGER.info("[Camafy] ship furniture kept in the shipyard by Valkyrien Skies: {}", kept);
        } catch (RuntimeException | LinkageError e) {
            Camafy.LOGGER.warn("[Camafy] couldn't keep ship furniture in the shipyard: {}", e.toString());
        }
    }

    private static final org.joml.Quaterniondc UNTURNED = new org.joml.Quaterniond();

    /**
     * The rotation VS Genesis turns {@code entity} by as it takes it along on a ship's travel (mixin
     * {@code genesis.GenesisShipyardFacingMixin}): none for an entity kept in a shipyard, whose facing is the ship's own and
     * goes with the ship's new turn; Genesis' own for everything else. A shipyard entity is noted as just taken to
     * {@code newLevel}, for {@link #onDismount}.
     */
    public static org.joml.Quaterniondc facingThroughTravel(Entity entity, ServerLevel newLevel, org.joml.Quaterniondc rotation) {
        if (entity == null || rotation == null || !Patches.isOn(PATCH) || !Ships.available()) return rotation;
        if (!Ships.inShipyard(entity.level(), entity.getX(), entity.getY(), entity.getZ())) return rotation;
        if (newLevel != null && newLevel.getServer() != null) {
            TRAVELLED.put(entity.getUUID(), new Travel(newLevel.dimension(), newLevel.getServer().getTickCount() + TRAVEL_TICKS));
        }
        return UNTURNED;
    }

    // ---- riders of a seat kept in a shipyard, through VS Genesis' travel ----

    /** How long after Genesis took a shipyard entity across its rider may wait for the ship (ticks). */
    private static final int TRAVEL_TICKS = 100, RESEAT_TICKS = 300, SETTLE_TICKS = 10;
    private record Travel(ResourceKey<Level> to, int until) {}
    private static final Map<UUID, Travel> TRAVELLED = new HashMap<>();
    private static final class Reseat {
        final Entity rider, seat;
        final int until;
        int managedAt = -1;
        Reseat(Entity rider, Entity seat, int until) {
            this.rider = rider;
            this.seat = seat;
            this.until = until;
        }
    }
    private static final List<Reseat> RESEATS = new ArrayList<>();

    /**
     * A rider let go of a seat Genesis has just taken into another world. Genesis puts the seat (kept in the shipyard: a
     * cushion, a Create seat) into the new world at once and seats its riders on it again, but VS moves the ship there a
     * tick or more later; until then no ship holds the seat's place, and VS's placing of a rider on a shipyard seat without
     * a ship ({@code WorldEntityHandler.positionSetFromVehicle}) unseats it, where Genesis put it: at the seat's offset from
     * the ship's old place in the old world's coordinates, away from where the ship comes down. Such a rider is noted, and
     * seated again on the same seat when the ship holds it ({@link #onServerTick}).
     */
    public static void onDismount(EntityMountEvent event) {
        Entity rider = event.getEntityMounting(), seat = event.getEntityBeingMounted();
        if (!event.isDismounting() || rider == null || seat == null || rider.level().isClientSide || TRAVELLED.isEmpty()) return;
        if (!(seat.level() instanceof ServerLevel level)) return;
        Travel travel = TRAVELLED.get(seat.getUUID());
        int now = level.getServer().getTickCount();
        if (travel == null || travel.until < now || !travel.to.equals(level.dimension()) || seat.isRemoved()) return;
        if (!Ships.inShipyard(level, seat.getX(), seat.getY(), seat.getZ()) || Ships.managing(level, seat.getX(), seat.getY(), seat.getZ()) != null) return;
        for (Reseat r : RESEATS) if (r.rider == rider) return;
        RESEATS.add(new Reseat(rider, seat, now + RESEAT_TICKS));
    }

    /**
     * Each rider waiting for its seat's ship: once a ship holds the seat's place it is moved to where the ship shows the seat,
     * and {@link #SETTLE_TICKS} later (the ship reaches the rider's client in that time) seated on it again. A rider that is
     * gone, seated elsewhere, in another world, or whose ship does not come within {@link #RESEAT_TICKS}, is left as it is.
     */
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!TRAVELLED.isEmpty()) {
            int now = event.getServer().getTickCount();
            TRAVELLED.values().removeIf(t -> t.until < now);
        }
        if (RESEATS.isEmpty()) return;
        int now = event.getServer().getTickCount();
        for (Iterator<Reseat> it = RESEATS.iterator(); it.hasNext(); ) {
            Reseat r = it.next();
            Entity rider = r.rider, seat = r.seat;
            if (rider.isRemoved() || seat.isRemoved() || rider.isPassenger() || rider.level() != seat.level() || now > r.until) {
                it.remove();
                continue;
            }
            Level level = seat.level();
            ShipRef ship = Ships.managing(level, seat.getX(), seat.getY(), seat.getZ());
            if (ship == null) continue;
            net.minecraft.world.phys.Vec3 at = ship.toWorld(seat.position());
            if (at == null) continue;
            if (r.managedAt < 0) r.managedAt = now;
            moveTo(rider, at);
            if (now - r.managedAt < SETTLE_TICKS) continue;
            boolean seated = rider.startRiding(seat, true);
            Camafy.LOGGER.info("[Camafy] ship furniture: {} {} on its seat after the ship's travel to {}", rider.getName().getString(),
                    seated ? "seated again" : "couldn't be seated again", level.dimension().location());
            it.remove();
        }
    }

    private static void moveTo(Entity rider, net.minecraft.world.phys.Vec3 at) {
        if (rider instanceof ServerPlayer player && rider.level() instanceof ServerLevel level) {
            player.teleportTo(level, at.x, at.y, at.z, player.getYRot(), player.getXRot());
        } else {
            rider.teleportTo(at.x, at.y, at.z);
        }
        rider.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        rider.fallDistance = 0F;
    }

    /** Whether {@code type} is ship furniture this run (the patch on and the type in the tag). */
    public static boolean isFurniture(EntityType<?> type) {
        return type.is(TAG) && Patches.isOn(PATCH);
    }
}
