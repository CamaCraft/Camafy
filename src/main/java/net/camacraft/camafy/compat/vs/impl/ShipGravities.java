package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.compat.gravity.GravitySources;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.valkyrienskies.core.api.ships.LoadedServerShip;
import org.valkyrienskies.core.api.ships.Ship;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;

/**
 * The gravity Valkyrien Skies, and the mods layered on it in the user's pack, actually apply to
 * a ship, m/s² on world axes. Every writer of ship gravity is consulted, most specific first:
 * <ol>
 * <li><b>VMod</b>'s per-ship {@code GravityController}, when a player gave the ship its own
 *     vector (it applies {@code (custom - dimension) × mass} each physics tick);</li>
 * <li><b>VS Genesis</b>'s space dimensions, which it sets to zero gravity directly on VS's
 *     physics world ({@code updateDimension} with a zero vector when the server starts),
 *     bypassing VS's parameter table, which still says (0, -10, 0) there;</li>
 * <li><b>VS</b>'s per-dimension parameters (datapack {@code vs_dimension_parameters}), else its
 *     default (0, -10, 0). Ad Astra ships none; since 0.1.8 Camafy adds Ad Astra's gravity for
 *     its orbits and planets ({@link AdAstraShipGravity}), and on a dedicated server's client,
 *     whose table is empty, mirrors that rule;</li>
 * </ol>
 * plus <b>VLib</b>'s per-ship listener, which lifts every ship by {@code (1 - multiplier) × 10}
 * m/s² where a dimension's settings ask it to. Moved here from Gravity Unbound's
 * {@code ShipGravity} (0.1.7), so ship-weight code in any mod reads the same answer. All
 * bridges are reflective and fail soft.
 */
public final class ShipGravities {
    private ShipGravities() {}

    /**
     * The dimension's gravity on VS's physics world: its parameter table (Camafy's Ad Astra
     * entries included), or zero in VS Genesis's space. A fresh vector.
     */
    public static Vector3d dimension(Level level) {
        if (GravitySources.isGenesisSpace(level)) return new Vector3d();
        if (level.isClientSide() && !VsTyped.hasParameters(level)) {
            Vector3d mirrored = AdAstraShipGravity.clientMirror(level.dimension());
            if (mirrored != null) return mirrored;
        }
        return VsTyped.dimensionGravity(level);
    }

    /** What a ship with no gravity of its own feels in this dimension: {@link #dimension} plus VLib's correction. */
    public static Vector3d ambient(Level level) {
        Vector3d gravity = dimension(level);
        VLib.addAdjustment(VsTyped.dimensionId(level), gravity);
        return gravity;
    }

    /** The gravity acting on this ship right now (server ships see VMod's vector; client ships the dimension's). */
    public static Vector3d actingOn(Level level, Ship ship) {
        if (ship instanceof LoadedServerShip server) {
            Vector3dc custom = VMod.customGravity(server);
            if (custom != null) return new Vector3d(custom);
        }
        return ambient(level);
    }

    /** VLib's dimension settings: a ship-gravity multiplier its physics listener applies as an upward force. */
    static final class VLib {
        @Nullable
        static final Object MANAGER;
        @Nullable
        static final MethodHandle SETTINGS_FOR;
        /** {@code getModifiedDimensions()}: the dimensions with settings, by plain dimension id. */
        @Nullable
        static final MethodHandle MODIFIED;
        @Nullable
        static final MethodHandle GRAVITY;
        @Nullable
        static final MethodHandle SHOULD_APPLY;
        static volatile boolean failed;

        static {
            Object manager = null;
            MethodHandle settingsFor = null, modified = null, gravity = null, shouldApply = null;
            if (ModPresence.isLoaded("vlib")) {
                try {
                    Class<?> managerClass = Class.forName("g_mungus.vlib.dimension.DimensionSettingsManager");
                    Class<?> settings = Class.forName("g_mungus.vlib.data.DimensionSettings");
                    MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                    manager = managerClass.getField("INSTANCE").get(null);
                    settingsFor = lookup.findVirtual(managerClass, "getSettingsForLevel", MethodType.methodType(settings, String.class));
                    modified = lookup.findVirtual(managerClass, "getModifiedDimensions", MethodType.methodType(Map.class));
                    gravity = lookup.findVirtual(settings, "getGravity", MethodType.methodType(double.class));
                    shouldApply = lookup.findVirtual(settings, "getShouldApplyGravity", MethodType.methodType(boolean.class));
                } catch (Throwable t) {
                    manager = null;
                    Camafy.LOGGER.warn("VLib is present but its dimension settings could not be read; ship gravity ignores them", t);
                }
            }
            MANAGER = manager;
            SETTINGS_FOR = settingsFor;
            MODIFIED = modified;
            GRAVITY = gravity;
            SHOULD_APPLY = shouldApply;
        }

        /**
         * Whether VLib has settings for this dimension (its {@code vlib/dimension-settings}
         * data: VS Genesis's space, Cosmos's planets); Camafy's Ad Astra sync leaves those alone.
         */
        static boolean manages(ResourceLocation dimension) {
            if (MANAGER == null || failed) return false;
            try {
                Map<?, ?> modified = (Map<?, ?>) MODIFIED.invoke(MANAGER);
                return modified != null && modified.containsKey(dimension.toString());
            } catch (Throwable t) {
                failed = true;
                Camafy.LOGGER.error("Reading VLib's dimension settings failed; ship gravity ignores them for this session", t);
                return false;
            }
        }

        /** Adds the per-mass force VLib's listener gives every ship in this VS dimension. */
        static void addAdjustment(String vsDimensionId, Vector3d gravity) {
            if (MANAGER == null || failed) return;
            try {
                Object settings = SETTINGS_FOR.invoke(MANAGER, vsDimensionId);
                if (settings == null) return;
                double multiplier = (double) GRAVITY.invoke(settings);
                boolean apply = (boolean) SHOULD_APPLY.invoke(settings);
                // VLib's GravityAttachment.physTick: (1 - multiplier) × 10 × mass, straight up,
                // whenever the multiplier isn't one and the dimension asks for it.
                if (apply && multiplier != 1.0) gravity.y += (1.0 - multiplier) * 10.0;
            } catch (Throwable t) {
                failed = true;
                Camafy.LOGGER.error("Reading VLib's dimension settings failed; ship gravity ignores them for this session", t);
            }
        }
    }

    /** VMod's per-ship gravity controller. */
    private static final class VMod {
        @Nullable
        static final Class<?> CONTROLLER;
        @Nullable
        static final MethodHandle USE_DIMENSION;
        @Nullable
        static final MethodHandle VECTOR;
        static volatile boolean failed;

        static {
            Class<?> controller = null;
            MethodHandle useDimension = null, vector = null;
            if (ModPresence.isLoaded("the_vmod")) {
                try {
                    controller = Class.forName("net.spaceeye.vmod.shipAttachments.GravityController");
                    MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                    useDimension = lookup.findVirtual(controller, "getUseDimensionGravity", MethodType.methodType(boolean.class));
                    vector = lookup.findVirtual(controller, "getGravityVector", MethodType.methodType(Vector3dc.class));
                } catch (Throwable t) {
                    controller = null;
                    Camafy.LOGGER.warn("VMod is present but its gravity controller could not be read; ship gravity ignores it", t);
                }
            }
            CONTROLLER = controller;
            USE_DIMENSION = useDimension;
            VECTOR = vector;
        }

        /** The ship's own gravity vector, or null when it has none (no controller, or one deferring to the dimension). */
        @Nullable
        static Vector3dc customGravity(LoadedServerShip ship) {
            if (CONTROLLER == null || failed) return null;
            try {
                Object controller = ship.getAttachment(CONTROLLER);
                if (controller == null || (boolean) USE_DIMENSION.invoke(controller)) return null;
                return (Vector3dc) VECTOR.invoke(controller);
            } catch (Throwable t) {
                failed = true;
                Camafy.LOGGER.error("Reading VMod's ship gravity failed; it is ignored for this session", t);
                return null;
            }
        }
    }
}
