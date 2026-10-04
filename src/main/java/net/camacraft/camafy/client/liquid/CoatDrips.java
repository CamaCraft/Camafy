package net.camacraft.camafy.client.liquid;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.camacraft.camafy.liquid.LiquidProperties;
import net.camacraft.camafy.liquid.Liquids;
import net.camacraft.camafy.liquid.coating.CoatNet;
import net.camacraft.camafy.liquid.coating.Coating;
import net.camacraft.camafy.liquid.coating.Coatings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

/**
 * The client half of {@link Coatings}: the coats the server sends ({@code camafy:coat}) kept per entity, answered
 * for by {@link Coatings#of} on this side, and drawn as drips in the liquid's colour falling off the coated body
 * (vanilla's falling-water particle, tinted; more the fuller the coat, none with particles on Minimal, none off
 * the player's own body in first person, none further than {@value #RANGE} blocks from the camera).
 *
 * @since 0.1.33
 */
public final class CoatDrips {
    private static final double RANGE = 48.0;
    /** Ticks between two drips off a body with a full coat. */
    private static final int DRIP_EVERY = 3;

    private record Entry(LiquidProperties liquid, int ticks, int max, long at) {
        int left(long now) {
            return (int) Math.max(0L, ticks - (now - at));
        }
    }

    private static final Int2ObjectOpenHashMap<Entry> COATS = new Int2ObjectOpenHashMap<>();
    private static long clock;
    private static long drips;
    @Nullable
    private static ClientLevel lastLevel;

    private CoatDrips() {}

    public static void init(IEventBus forgeBus) {
        CoatNet.setClientSink(CoatDrips::received);
        Coatings.setClientLookup(CoatDrips::lookup);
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

    @Nullable
    private static Coating lookup(Entity entity) {
        synchronized (COATS) {
            Entry e = COATS.get(entity.getId());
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

    /** Drips drawn since the game started (for the harness). */
    public static long drips() {
        return drips;
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level != lastLevel) {
            synchronized (COATS) {
                COATS.clear();
            }
            lastLevel = level;
        }
        if (level == null || mc.isPaused()) return;
        clock++;
        synchronized (COATS) {
            if (COATS.isEmpty()) return;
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
                AABB box = entity.getBoundingBox();
                double x = box.minX + random.nextDouble() * box.getXsize();
                double z = box.minZ + random.nextDouble() * box.getZsize();
                double y = box.minY + (0.35 + 0.6 * random.nextDouble()) * box.getYsize();
                Particle drip = mc.particleEngine.createParticle(ParticleTypes.FALLING_WATER, x, y, z, 0.0, 0.0, 0.0);
                if (drip != null) {
                    drips++;
                    int tint = coat.liquid.tint();
                    drip.setColor((tint >> 16 & 0xFF) / 255.0F, (tint >> 8 & 0xFF) / 255.0F, (tint & 0xFF) / 255.0F);
                }
            }
        }
    }
}
