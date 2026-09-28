package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.compat.gravity.GravitySources;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.valkyrienskies.mod.common.config.DimensionParametersResolver;
import org.valkyrienskies.mod.common.config.DimensionParametersResolver.Parameters;
import org.valkyrienskies.mod.util.McMathUtilKt;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Valkyrien Skies ships feel Ad Astra's gravity (0.1.8). VS gives every dimension without a
 * {@code vs_dimension_parameters} entry its default gravity, (0, -10, 0) m/s² ("10 = 1 g"), and
 * Ad Astra (1.15) ships no entries, so a ship fell at full Earth gravity in its orbits and on
 * the Moon.
 *
 * <p>How VS 2.4.11 applies dimension gravity (read from its jar): the parameter table
 * ({@link DimensionParametersResolver}, a datapack reload listener, filled before the server
 * is built) is read once per dimension, when its level is constructed
 * ({@code MixinServerLevel} at {@code ServerLevel.<init>} RETURN, the overworld from
 * {@code MixinMinecraftServer} in {@code createLevels}), and handed to the physics world's
 * {@code addDimension(id, yRange, gravity, seaLevel, maxY)}; a dimension without an entry gets
 * (0, -10, 0), sea level 62 and air up to y 962. Nothing reads the table again: a
 * {@code /reload} swaps it for a fresh one, but the physics world keeps what it was given.
 *
 * <p>So Camafy adds its entries to that table when the server is about to start: after the
 * datapacks are loaded (Ad Astra's planet data, VS's table, VLib's settings) and before any
 * level exists. VS then gives each dimension Ad Astra's gravity itself, through the same path
 * a datapack entry takes; no VS internals are called. Each entry is
 * {@code (0, -10 × fraction, 0)} with {@code fraction} Ad Astra's {@code GravityApi} value
 * (planet m/s² / 9.807: every orbit 0, the Moon 0.1654), and VS's own defaults for sea level
 * and air (62, 962), so only gravity changes. Every dimension that exists and is in Ad Astra's
 * planet data counts, addon planets included; left alone are dimensions that already have an
 * entry (from any datapack: VS's own for the overworld, nether and end, or a pack's), VS
 * Genesis's space (Genesis zeroes it on the physics world itself) and dimensions VLib has
 * settings for (its listener corrects ship gravity there). The entries carry
 * {@link #PRIORITY}, below any a datapack can have, and are put back after each
 * {@code /reload} and taken out when the server stops, so the table always says what the
 * physics world does: {@link VsTyped#dimensionGravity} (and the facade's
 * {@code Ships.dimensionGravity}, {@code shipGravity}, {@code ShipRef.gravity}) read it. They
 * go into the table VS holds, not a copy of it, because other mods keep a reference to it
 * (VMod's {@code VSGravityManager} reads its dimension gravity from the table it found).
 *
 * <p>Clients: in singleplayer the table is shared with the integrated server. A client of a
 * dedicated server never has one (VS fills it from server datapacks), so there
 * {@link #clientMirror} answers with the rule above for dimensions the table doesn't list.
 */
public final class AdAstraShipGravity {
    private AdAstraShipGravity() {}

    /** VS's sea level and top of the air for a dimension without parameters, kept so only gravity changes. */
    static final double VS_DEFAULT_SEA_LEVEL = 62.0;
    static final double VS_DEFAULT_MAX_Y = 962.0;
    /** Below any datapack entry (VS's own are -1, a pack's default 0), and how Camafy recognises its own. */
    public static final int PRIORITY = Integer.MIN_VALUE;

    /** Entries this server added to VS's table, by VS dimension id. Empty between servers. */
    private static volatile Map<String, Parameters> added = Map.of();

    /**
     * Server start, before the levels are built: adds Ad Astra's gravity to VS's parameter table
     * for every dimension it applies to (see the class notes). Returns the line to log, or null
     * when Ad Astra gives no dimension a gravity.
     */
    @Nullable
    public static String apply(MinecraftServer server) {
        added = Map.of();
        if (!GravitySources.adAstraActive()) return null;
        if (!CamafyConfig.adAstraShipGravity()) {
            return "Ad Astra ship gravity is off (valkyrienSkies.adAstraShipGravity in " + CamafyConfig.FILE_NAME
                    + "): Valkyrien Skies ships fall at Earth gravity in Ad Astra's dimensions";
        }
        Map<String, Parameters> table = DimensionParametersResolver.INSTANCE.getDimensionMap();
        List<ResourceLocation> ids = new ArrayList<>(server.registryAccess().registryOrThrow(Registries.LEVEL_STEM).keySet());
        ids.sort(Comparator.comparing(ResourceLocation::toString));
        Map<String, Parameters> mine = new LinkedHashMap<>();
        List<String> set = new ArrayList<>();
        List<String> kept = new ArrayList<>();
        for (ResourceLocation id : ids) {
            ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
            double fraction = GravitySources.adAstraDimensionFraction(key);
            if (Double.isNaN(fraction)) continue; // not one of Ad Astra's, or its gravity is off
            String vsId = VsTyped.dimensionId(key);
            Parameters listed = table.get(vsId);
            if (listed != null && listed.getPriority() != PRIORITY) {
                kept.add(id + " (a vs_dimension_parameters entry sets " + describe(listed.getGravity()) + ")");
                continue;
            }
            if (GravitySources.isGenesisSpace(key)) {
                kept.add(id + " (VS Genesis's space)");
                continue;
            }
            if (ShipGravities.VLib.manages(id)) {
                kept.add(id + " (VLib's dimension settings)");
                continue;
            }
            Vector3d gravity = shipGravity(fraction);
            mine.put(vsId, new Parameters(VS_DEFAULT_MAX_Y, VS_DEFAULT_SEA_LEVEL, gravity, PRIORITY));
            set.add(id + (fraction == 0.0 ? " 0 g" : String.format(Locale.ROOT, " %.3f g", fraction)));
        }
        if (!mine.isEmpty()) edit(t -> t.putAll(mine));
        added = Map.copyOf(mine);
        if (set.isEmpty() && kept.isEmpty()) return null;
        StringBuilder line = new StringBuilder("Ad Astra ship gravity: ");
        line.append(set.isEmpty() ? "no dimension needed it" : "Valkyrien Skies ships now fall at Ad Astra's gravity in "
                + String.join(", ", set));
        if (!kept.isEmpty()) line.append("; left alone: ").append(String.join(", ", kept));
        return line.append(" (off with valkyrienSkies.adAstraShipGravity in ").append(CamafyConfig.FILE_NAME).append(')').toString();
    }

    /**
     * After a {@code /reload}: VS's table is a fresh one again, while the physics world still has
     * Camafy's gravity, so the entries go back in. One a datapack now lists is left to it (VS
     * applies it from the next server start); returns a note about those, or null.
     */
    @Nullable
    public static String reapply() {
        Map<String, Parameters> mine = added;
        if (mine.isEmpty()) return null;
        List<String> taken = new ArrayList<>();
        edit(table -> {
            taken.clear();
            for (Map.Entry<String, Parameters> e : mine.entrySet()) {
                Parameters listed = table.get(e.getKey());
                if (listed == e.getValue()) continue;
                if (listed == null || listed.getPriority() == PRIORITY) {
                    table.put(e.getKey(), e.getValue());
                } else {
                    taken.add(e.getKey());
                }
            }
        });
        return taken.isEmpty() ? null : "Ad Astra ship gravity: a datapack now sets " + String.join(", ", taken)
                + "; Valkyrien Skies applies it from the next server start";
    }

    /** Server stopped: takes Camafy's entries out of VS's table (it outlives the server in singleplayer). */
    public static void clear() {
        Map<String, Parameters> mine = added;
        added = Map.of();
        if (mine.isEmpty()) return;
        edit(table -> table.entrySet().removeIf(e -> mine.get(e.getKey()) == e.getValue()));
    }

    /**
     * Changes VS's table in place, so whoever holds it sees the change; swaps in a changed copy
     * only if the table can't be changed (VS 2.4.11's is a plain HashMap).
     */
    private static void edit(Consumer<Map<String, Parameters>> change) {
        Map<String, Parameters> table = DimensionParametersResolver.INSTANCE.getDimensionMap();
        try {
            change.accept(table);
        } catch (UnsupportedOperationException e) {
            Map<String, Parameters> copy = new HashMap<>(table);
            change.accept(copy);
            DimensionParametersResolver.INSTANCE.setDimensionMap(copy);
        }
    }

    /**
     * What a dedicated server most likely gave a dimension its table doesn't list on this client
     * (a client's table is empty): Ad Astra's gravity by the same rule, or null where the rule
     * doesn't apply. It can't see the server's datapacks, VLib settings or config.
     */
    @Nullable
    static Vector3d clientMirror(ResourceKey<Level> dimension) {
        if (!CamafyConfig.adAstraShipGravity()) return null;
        double fraction = GravitySources.adAstraDimensionFraction(dimension);
        if (Double.isNaN(fraction) || GravitySources.isGenesisSpace(dimension)
                || ShipGravities.VLib.manages(dimension.location())) return null;
        return shipGravity(fraction);
    }

    /** VS's default gravity (0, -10, 0) scaled by Ad Astra's fraction of Earth's: VS's 10 = 1 g. */
    static Vector3d shipGravity(double fraction) {
        // + 0: an orbit's 0 × -10 is -0.0
        return new Vector3d(McMathUtilKt.getDEFAULT_WORLD_GRAVITY()).mul(fraction).add(0.0, 0.0, 0.0);
    }

    /** A gravity vector for the log, in VS's m/s^2 (10 = 1 g). */
    private static String describe(Vector3dc g) {
        return String.format(Locale.ROOT, "(%.3f, %.3f, %.3f) m/s^2", g.x(), g.y(), g.z());
    }
}
