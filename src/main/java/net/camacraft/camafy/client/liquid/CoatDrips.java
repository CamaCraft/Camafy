package net.camacraft.camafy.client.liquid;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.liquid.LiquidProperties;
import net.camacraft.camafy.liquid.Liquids;
import net.camacraft.camafy.liquid.coating.CoatNet;
import net.camacraft.camafy.liquid.coating.Coating;
import net.camacraft.camafy.liquid.coating.Coatings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Vector3d;

/**
 * The client half of {@link Coatings}: the coats the server sends ({@code camafy:coat}) kept per entity, answered
 * for by {@link Coatings#of} on this side, and drawn as drips in the liquid's colour falling off the coated body
 * (vanilla's falling-water particle, tinted; more the fuller the coat, none with particles on Minimal, none off
 * the player's own body in first person, none further than {@value #RANGE} blocks from the camera).
 *
 * <p>Since 0.1.35 coated Valkyrien Skies ships drip too ({@link Coatings#ofShip} answers on this side): from the
 * undersides of their blocks (the faces that look down the ship axis nearest the world's down, with no block of the
 * ship under them; at most {@value #MAX_UNDER} of them kept per ship, sampled evenly, listed again every
 * {@value #UNDER_TICKS} ticks), about one drip a second per such face with a full coat, at most
 * {@value #SHIP_DRIPS_PER_TICK} a tick off one ship and {@value #ALL_SHIP_DRIPS_PER_TICK} off all of them.
 *
 * <p>Since 0.1.119 nothing drips under a liquid: a body in any liquid (the fluid heights the client works out for it
 * each tick, the box touching a liquid's volume) drips only once it is out, a ship's drip whose start lies under a
 * liquid's surface (the undersides of a ship afloat) is left out, and a drip that falls into a liquid ends there
 * ({@link DripLandings#underLiquid}). The coat itself is the server's and runs as before.
 *
 * @since 0.1.33
 */
public final class CoatDrips {
    private static final double RANGE = 48.0;
    /** Ticks between two drips off a body with a full coat. */
    private static final int DRIP_EVERY = 3;
    /** Underside faces kept per ship, ticks before they are listed again, drips a tick off one ship and off all. */
    private static final int MAX_UNDER = 256, UNDER_TICKS = 100, SHIP_DRIPS_PER_TICK = 4, ALL_SHIP_DRIPS_PER_TICK = 16;

    private record Entry(LiquidProperties liquid, int ticks, int max, long at) {
        int left(long now) {
            return (int) Math.max(0L, ticks - (now - at));
        }
    }

    /** A ship's underside blocks (shipyard, sampled), how many it has in all, the ship axis they face, when listed. */
    private record Under(long[] cells, int total, Direction down, long builtAt) {
        static Under of(ShipRef ship, Direction down, long now, RandomSource random) {
            LongOpenHashSet blocks = new LongOpenHashSet();
            ship.forEachBlock(s -> !s.isAir(), (pos, state) -> blocks.add(pos.asLong()));
            LongArrayList kept = new LongArrayList();
            int total = 0;
            var it = blocks.iterator();
            while (it.hasNext()) {
                long packed = it.nextLong();
                if (blocks.contains(BlockPos.offset(packed, down))) continue;
                total++;
                if (kept.size() < MAX_UNDER) {
                    kept.add(packed);
                } else {
                    int slot = random.nextInt(total);
                    if (slot < MAX_UNDER) kept.set(slot, packed);
                }
            }
            return new Under(kept.toLongArray(), total, down, now);
        }
    }

    private static final Int2ObjectOpenHashMap<Entry> COATS = new Int2ObjectOpenHashMap<>();
    /** Ships' coats, by ship id; guarded by {@link #COATS} as well. */
    private static final Long2ObjectOpenHashMap<Entry> SHIP_COATS = new Long2ObjectOpenHashMap<>();
    private static final Long2ObjectOpenHashMap<Under> UNDERS = new Long2ObjectOpenHashMap<>();
    private static final Long2LongOpenHashMap SHIP_DRIPS = new Long2LongOpenHashMap();
    private static long clock;
    private static long drips, shipDrips;
    /** Drips left out because their body was in a liquid or their start under one (0.1.119). */
    private static long heldInLiquid;
    @Nullable
    private static ClientLevel lastLevel;

    private CoatDrips() {}

    public static void init(IEventBus forgeBus) {
        CoatNet.setClientSink(CoatDrips::received);
        CoatNet.setShipSink(CoatDrips::receivedShips);
        Coatings.setClientLookup(CoatDrips::lookup);
        Coatings.setClientShipLookup(CoatDrips::shipLookup);
        forgeBus.addListener(CoatDrips::onClientTick);
    }

    private static void received(int entityId, String liquid, int ticks, int max) {
        synchronized (COATS) {
            ResourceLocation id = liquid.isEmpty() ? null : ResourceLocation.tryParse(liquid);
            LiquidProperties props = id == null ? null : Liquids.get(id).orElse(null);
            if (props == null || ticks <= 0) COATS.remove(entityId);
            else COATS.put(entityId, new Entry(props, ticks, Math.max(ticks, max), clock));
        }
    }

    /** The level's coated ships (all of them: any other ship has no coat). */
    private static void receivedShips(long[] ids, String[] liquids, int[] ticks, int[] max) {
        synchronized (COATS) {
            levelChanged(Minecraft.getInstance().level); // sent as the player arrives: before the tick notices the new level
            SHIP_COATS.clear();
            for (int i = 0; i < ids.length; i++) {
                ResourceLocation id = ResourceLocation.tryParse(liquids[i]);
                LiquidProperties props = id == null ? null : Liquids.get(id).orElse(null);
                if (props != null && ticks[i] > 0) SHIP_COATS.put(ids[i], new Entry(props, ticks[i], Math.max(ticks[i], max[i]), clock));
            }
            UNDERS.keySet().removeIf((java.util.function.LongPredicate) id -> !SHIP_COATS.containsKey(id));
        }
    }

    @Nullable
    private static Coating lookup(Entity entity) {
        synchronized (COATS) {
            Entry e = COATS.get(entity.getId());
            if (e == null) return null;
            int left = e.left(clock);
            return left <= 0 ? null : new Coating(e.liquid, left, e.max);
        }
    }

    @Nullable
    private static Coating shipLookup(long shipId) {
        synchronized (COATS) {
            Entry e = SHIP_COATS.get(shipId);
            if (e == null) return null;
            int left = e.left(clock);
            return left <= 0 ? null : new Coating(e.liquid, left, e.max);
        }
    }

    /** How many entities this client knows to be coated (for the harness). */
    public static int count() {
        synchronized (COATS) {
            return COATS.size();
        }
    }

    /** Drips drawn off entities since the game started (for the harness). */
    public static long drips() {
        return drips;
    }

    /**
     * Drips left out since the game started because the body was in a liquid, or a ship's drip would have started
     * under one (for the harness).
     *
     * @since 0.1.119
     */
    public static long heldInLiquid() {
        return heldInLiquid;
    }

    /**
     * How many ships this client knows to be coated (for the harness).
     *
     * @since 0.1.35
     */
    public static int shipCount() {
        synchronized (COATS) {
            return SHIP_COATS.size();
        }
    }

    /**
     * Drips drawn off ships since the game started (for the harness).
     *
     * @since 0.1.35
     */
    public static long shipDrips() {
        return shipDrips;
    }

    /**
     * Drips drawn off one ship since the game started (for the harness).
     *
     * @since 0.1.35
     */
    public static long shipDrips(long shipId) {
        synchronized (COATS) {
            return SHIP_DRIPS.get(shipId);
        }
    }

    /** Forgets every coat when the client's level is another one (a world left, another dimension). */
    private static void levelChanged(@Nullable ClientLevel level) {
        if (level == lastLevel) return;
        COATS.clear();
        SHIP_COATS.clear();
        UNDERS.clear();
        lastLevel = level;
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        synchronized (COATS) {
            levelChanged(level);
        }
        if (level == null || mc.isPaused()) return;
        clock++;
        synchronized (COATS) {
            if (COATS.isEmpty() && SHIP_COATS.isEmpty()) return;
            boolean draw = mc.options.particles().get() != ParticleStatus.MINIMAL;
            Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
            RandomSource random = level.getRandom();
            var it = COATS.int2ObjectEntrySet().iterator();
            while (it.hasNext()) {
                Int2ObjectMap.Entry<Entry> e = it.next();
                Entry coat = e.getValue();
                int left = coat.left(clock);
                if (left <= 0) {
                    it.remove();
                    continue;
                }
                if (!draw) continue;
                Entity entity = level.getEntity(e.getIntKey());
                if (entity == null || entity.isInvisible()) continue;
                if (entity == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()) continue;
                if (entity.distanceToSqr(camera) > RANGE * RANGE) continue;
                // fewer drips as the coat runs down: every third tick with a full coat
                float strength = Math.min(1.0F, left / (float) Math.max(1, coat.max));
                if (random.nextFloat() >= (0.25F + 0.75F * strength) / DRIP_EVERY) continue;
                // in a liquid (any: water drips under water make no sense): it drips once it is out (0.1.119)
                if (entity.isInFluidType()) {
                    heldInLiquid++;
                    continue;
                }
                AABB box = entity.getBoundingBox();
                double x = box.minX + random.nextDouble() * box.getXsize();
                double z = box.minZ + random.nextDouble() * box.getZsize();
                double y = box.minY + (0.35 + 0.6 * random.nextDouble()) * box.getYsize();
                Particle drip = mc.particleEngine.createParticle(ParticleTypes.FALLING_WATER, x, y, z, 0.0, 0.0, 0.0);
                if (drip != null) {
                    drips++;
                    tint(drip, coat.liquid.tint());
                    DripLandings.mark(drip, coat.liquid.viscosity() >= 4000);
                }
            }
            shipTick(mc, level, camera, random, draw);
        }
    }

    /** Drips off the coated ships' undersides. */
    private static void shipTick(Minecraft mc, ClientLevel level, Vec3 camera, RandomSource random, boolean draw) {
        if (SHIP_COATS.isEmpty()) {
            UNDERS.clear();
            return;
        }
        boolean ships = Ships.available();
        int budget = ALL_SHIP_DRIPS_PER_TICK;
        Vector3d p = new Vector3d();
        var it = SHIP_COATS.long2ObjectEntrySet().iterator();
        while (it.hasNext()) {
            Long2ObjectMap.Entry<Entry> e = it.next();
            long id = e.getLongKey();
            Entry coat = e.getValue();
            int left = coat.left(clock);
            if (left <= 0) {
                it.remove();
                UNDERS.remove(id);
                continue;
            }
            if (!draw || !ships || budget <= 0) continue;
            try {
                ShipRef ship = Ships.byId(level, id);
                if (ship == null) continue;
                AABB box = ship.worldAabb();
                if (box == null) continue;
                double dx = Math.max(0.0, Math.max(box.minX - camera.x, camera.x - box.maxX));
                double dy = Math.max(0.0, Math.max(box.minY - camera.y, camera.y - box.maxY));
                double dz = Math.max(0.0, Math.max(box.minZ - camera.z, camera.z - box.maxZ));
                if (dx * dx + dy * dy + dz * dz > RANGE * RANGE) continue;
                Matrix4d toWorld = ship.shipToWorld(ShipRef.Pose.TICK);
                if (toWorld == null) continue;
                Direction down = downAxis(toWorld, p);
                Under under = UNDERS.get(id);
                if (under == null || under.down != down || clock - under.builtAt >= UNDER_TICKS) {
                    under = Under.of(ship, down, clock, random);
                    UNDERS.put(id, under);
                }
                if (under.cells.length == 0) continue;
                // about one drip a second off each underside face with a full coat, a quarter of that as it runs out
                float strength = Math.min(1.0F, left / (float) Math.max(1, coat.max));
                double rate = under.total * (0.25 + 0.75 * strength) / 20.0;
                int n = (int) rate + (random.nextDouble() < rate - Math.floor(rate) ? 1 : 0);
                n = Math.min(n, Math.min(SHIP_DRIPS_PER_TICK, budget));
                for (int k = 0; k < n; k++) {
                    long packed = under.cells[random.nextInt(under.cells.length)];
                    // a point on the block's face towards the ship's down, a little out from it
                    double u = random.nextDouble() * 0.8 - 0.4, v = random.nextDouble() * 0.8 - 0.4;
                    double ax = BlockPos.getX(packed) + 0.5 + down.getStepX() * 0.52;
                    double ay = BlockPos.getY(packed) + 0.5 + down.getStepY() * 0.52;
                    double az = BlockPos.getZ(packed) + 0.5 + down.getStepZ() * 0.52;
                    switch (down.getAxis()) {
                        case X -> p.set(ax, ay + u, az + v);
                        case Y -> p.set(ax + u, ay, az + v);
                        default -> p.set(ax + u, ay + v, az);
                    }
                    toWorld.transformPosition(p);
                    // the underside of a ship afloat is in the water: no drip starts under a liquid (0.1.119)
                    if (DripLandings.underLiquid(level, p.x, p.y, p.z)) {
                        heldInLiquid++;
                        continue;
                    }
                    Particle drip = mc.particleEngine.createParticle(ParticleTypes.FALLING_WATER, p.x, p.y, p.z, 0.0, 0.0, 0.0);
                    if (drip == null) continue;
                    budget--;
                    shipDrips++;
                    SHIP_DRIPS.addTo(id, 1L);
                    tint(drip, coat.liquid.tint());
                    DripLandings.mark(drip, coat.liquid.viscosity() >= 4000);
                }
            } catch (RuntimeException ignored) {
                // a ship half unloaded this tick: drips again next time
            }
        }
    }

    /** The ship axis that points most nearly down in the world. */
    private static Direction downAxis(Matrix4d toWorld, Vector3d scratch) {
        Direction best = Direction.DOWN;
        double lowest = Double.MAX_VALUE;
        for (Direction d : Direction.values()) {
            scratch.set(d.getStepX(), d.getStepY(), d.getStepZ());
            toWorld.transformDirection(scratch);
            if (scratch.y < lowest) {
                lowest = scratch.y;
                best = d;
            }
        }
        return best;
    }

    private static void tint(Particle drip, int tint) {
        drip.setColor((tint >> 16 & 0xFF) / 255.0F, (tint >> 8 & 0xFF) / 255.0F, (tint & 0xFF) / 255.0F);
    }
}
