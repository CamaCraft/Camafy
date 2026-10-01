package net.camacraft.camafy.weather;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.weather.impl.ClientInfluences;
import net.camacraft.camafy.weather.impl.LevelInfluences;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Atmospheric influences: what one mod does to the air that another mod's weather answers to,
 * without either knowing the other. A source is published under an owner and a kind
 * ({@link #CONTAMINATION}, {@link #DUST}, {@link #HEAT}, {@link #COOLING}, {@link #IONIZATION},
 * or any id a mod makes up), either at a place with a radius or everywhere in the dimension, with
 * a strength that fades linearly to nothing over its lifetime (or holds until retracted). Anyone
 * asks {@link #at}: the sum of every source's strength there, 1 meaning "as much as a big event
 * makes". Sources are saved with the dimension and sent to clients, so both sides can ask.
 * <pre>{@code
 * // Space Events, when a meteor bursts:
 * Influences.publish(level, id("meteor_" + uuid), Influences.CONTAMINATION, x, z, 300, 1.0F, 24000);
 * // More Weathers, deciding whether acid rain may start here:
 * if (Influences.at(level, Influences.CONTAMINATION, surface) >= 0.5F) ...
 * }</pre>
 * Publishing again under the same owner and kind replaces the earlier source (its clock restarts).
 * Server thread for publishing; queries on either side, any thread that may read the level.
 *
 * @since 0.1.16
 */
public final class Influences {
    /** Sulphur, smoke and fallout in the air: what acid rain needs. */
    public static final ResourceLocation CONTAMINATION = Camafy.id("contamination");
    /** Dust and ash thrown up: dusty haze, sandstorms, ash fall. */
    public static final ResourceLocation DUST = Camafy.id("dust");
    /** Warmer than the season: heat waves, mirages. */
    public static final ResourceLocation HEAT = Camafy.id("heat");
    /** Colder than the season: mist, fog, frost. */
    public static final ResourceLocation COOLING = Camafy.id("cooling");
    /** A charged sky (a solar flare): auroras, static. */
    public static final ResourceLocation IONIZATION = Camafy.id("ionization");

    /** A source lives at most this long (a fortnight of game days); longer asks are cut to it. */
    public static final int MAX_LIFETIME = 24000 * 14;
    /** The outer part of a source's radius over which it fades to nothing (like a weather cell's edge). */
    public static final float FALLOFF = 0.3F;

    private Influences() {}

    /**
     * One published source. {@code everywhere} sources have no place; the rest fade to nothing
     * over the outer {@value #FALLOFF} of their radius. {@code lifetime} is in ticks from
     * {@code start} (game time), or -1 to hold until retracted.
     */
    public record Source(ResourceLocation owner, ResourceLocation kind, boolean everywhere, double x, double z, double radius,
                         float strength, long start, int lifetime) {
        public Source {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(kind, "kind");
        }

        /** The strength now, its fade counted: {@code strength} at {@code start}, 0 at {@code start + lifetime}. */
        public float strengthAt(long gameTime) {
            if (lifetime < 0) return strength;
            if (lifetime == 0) return 0.0F;
            long age = gameTime - start;
            if (age < 0) return strength;
            return strength * Mth.clamp(1.0F - age / (float) lifetime, 0.0F, 1.0F);
        }

        /** 1 inside the source's core, fading to 0 at its radius; 1 everywhere for a placeless source. */
        public float factorAt(double px, double pz) {
            if (everywhere) return 1.0F;
            double dx = px - x, dz = pz - z;
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d >= radius) return 0.0F;
            double edge = radius * FALLOFF;
            if (edge <= 0.0 || d <= radius - edge) return 1.0F;
            double t = (radius - d) / edge;
            return (float) (t * t * (3.0 - 2.0 * t));
        }

        /** This source's contribution at a place, now. */
        public float at(double px, double pz, long gameTime) {
            float s = strengthAt(gameTime);
            return s <= 0.0F ? 0.0F : s * factorAt(px, pz);
        }

        /** Whether the source has faded to nothing. */
        public boolean expired(long gameTime) {
            return lifetime >= 0 && gameTime - start >= lifetime;
        }

        /** Ticks until it has faded to nothing; -1 for one that holds. */
        public long remaining(long gameTime) {
            return lifetime < 0 ? -1 : Math.max(0, start + lifetime - gameTime);
        }

        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putString("owner", owner.toString());
            tag.putString("kind", kind.toString());
            tag.putBoolean("everywhere", everywhere);
            tag.putDouble("x", x);
            tag.putDouble("z", z);
            tag.putDouble("radius", radius);
            tag.putFloat("strength", strength);
            tag.putLong("start", start);
            tag.putInt("lifetime", lifetime);
            return tag;
        }

        public static Source load(CompoundTag tag) {
            return new Source(Objects.requireNonNull(ResourceLocation.tryParse(tag.getString("owner")), "owner"),
                    Objects.requireNonNull(ResourceLocation.tryParse(tag.getString("kind")), "kind"),
                    tag.getBoolean("everywhere"), tag.getDouble("x"), tag.getDouble("z"), tag.getDouble("radius"),
                    tag.getFloat("strength"), tag.getLong("start"), tag.getInt("lifetime"));
        }

        public void write(FriendlyByteBuf buf) {
            buf.writeResourceLocation(owner);
            buf.writeResourceLocation(kind);
            buf.writeBoolean(everywhere);
            buf.writeDouble(x);
            buf.writeDouble(z);
            buf.writeDouble(radius);
            buf.writeFloat(strength);
            buf.writeLong(start);
            buf.writeInt(lifetime);
        }

        public static Source read(FriendlyByteBuf buf) {
            return new Source(buf.readResourceLocation(), buf.readResourceLocation(), buf.readBoolean(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readLong(), buf.readInt());
        }
    }

    // ---- publishing (server) ------------------------------------------------------------------

    /**
     * Publishes (or replaces) {@code owner}'s source of {@code kind} at a place: full strength
     * within the inner {@code 1 - FALLOFF} of {@code radius}, none beyond it, fading to nothing over
     * {@code lifetimeTicks} (-1: until {@link #retract}). Returns the source. Server thread only.
     */
    public static Source publish(ServerLevel level, ResourceLocation owner, ResourceLocation kind, double x, double z, double radius,
                                 float strength, int lifetimeTicks) {
        Source s = new Source(owner, kind, false, x, z, Math.max(1.0, radius), Math.max(0.0F, strength), level.getGameTime(),
                lifetimeTicks < 0 ? -1 : Math.min(lifetimeTicks, MAX_LIFETIME));
        LevelInfluences.of(level).put(s);
        return s;
    }

    /** As {@link #publish}, but everywhere in the dimension (a solar flare, a meteor shower's dust). */
    public static Source publishEverywhere(ServerLevel level, ResourceLocation owner, ResourceLocation kind, float strength, int lifetimeTicks) {
        Source s = new Source(owner, kind, true, 0.0, 0.0, 0.0, Math.max(0.0F, strength), level.getGameTime(),
                lifetimeTicks < 0 ? -1 : Math.min(lifetimeTicks, MAX_LIFETIME));
        LevelInfluences.of(level).put(s);
        return s;
    }

    /** Removes {@code owner}'s source of {@code kind}. Returns whether there was one. */
    public static boolean retract(ServerLevel level, ResourceLocation owner, ResourceLocation kind) {
        return LevelInfluences.of(level).remove(owner, kind);
    }

    /** Removes every source {@code owner} published in the level. Returns how many. */
    public static int retractAll(ServerLevel level, ResourceLocation owner) {
        return LevelInfluences.of(level).removeAll(owner);
    }

    /** Removes every source in the level (tests, {@code /weather influence clear}). Returns how many. */
    public static int clear(ServerLevel level) {
        return LevelInfluences.of(level).clear();
    }

    // ---- queries (both sides) -----------------------------------------------------------------

    /** Every live source in the level (a copy), on either side. */
    public static List<Source> sources(Level level) {
        return new ArrayList<>(live(level));
    }

    /** The live sources of one kind (a copy). */
    public static List<Source> sources(Level level, ResourceLocation kind) {
        List<Source> out = new ArrayList<>();
        for (Source s : live(level)) {
            if (s.kind.equals(kind)) out.add(s);
        }
        return out;
    }

    /**
     * How much of {@code kind} is in the air at {@code (x, z)} now: every source's strength there
     * added up (0 with none). 1 is "as much as a big event makes"; sources add, so two meteors make
     * 2. Not clamped.
     */
    public static float at(Level level, ResourceLocation kind, double x, double z) {
        List<Source> sources = live(level);
        if (sources.isEmpty()) return 0.0F;
        long now = level.getGameTime();
        float total = 0.0F;
        for (Source s : sources) {
            if (s.kind.equals(kind)) total += s.at(x, z, now);
        }
        return total;
    }

    public static float at(Level level, ResourceLocation kind, BlockPos pos) {
        return at(level, kind, pos.getX() + 0.5, pos.getZ() + 0.5);
    }

    /** The strongest single source of {@code kind} anywhere in the level, now (0 with none). */
    public static float peak(Level level, ResourceLocation kind) {
        long now = level.getGameTime();
        float best = 0.0F;
        for (Source s : live(level)) {
            if (s.kind.equals(kind)) best = Math.max(best, s.strengthAt(now));
        }
        return best;
    }

    /** Whether any source of {@code kind} is live in the level. */
    public static boolean any(Level level, ResourceLocation kind) {
        long now = level.getGameTime();
        for (Source s : live(level)) {
            if (s.kind.equals(kind) && !s.expired(now)) return true;
        }
        return false;
    }

    private static List<Source> live(Level level) {
        if (level instanceof ServerLevel server) return LevelInfluences.of(server).sources();
        return ClientInfluences.sources(level.dimension().location());
    }
}
