package net.camacraft.camafy.compat.scale;

import net.camacraft.camafy.compat.SoftDep;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;

/**
 * How big an entity is next to its normal size, and how far its own velocity really moves it,
 * whatever resized it: vanilla babies, slime sizes, Forge's size event, or a size mod such as
 * Pehkui (which Genesis bundles).
 *
 * <p><b>Size</b> ({@link #widthFactor}, {@link #heightFactor}) is read generically from
 * {@code getDimensions} and the entity's actual box, so it needs no size mod's API: Pehkui scales
 * {@code Entity.getDimensions} (and the player, armour stand and camel overrides) at their return.
 *
 * <p><b>Motion</b> ({@link #motion}) is the one thing that can't be seen generically. Pehkui
 * multiplies every self-driven move ({@code MoverType.SELF} and {@code PLAYER}, which is how mobs,
 * boats and players move by their {@code deltaMovement}) by the entity's motion scale, when its
 * {@code scaledMotion} setting is on (the default). A mob shrunk to 1/16 therefore travels 1/16 of
 * its {@code deltaMovement} per tick: a mod that sets a velocity to move it a real distance (a lead
 * dragging it, a throw, a launch) must divide by {@link #motion}, or the push is 16 times too
 * weak (and 4 times too strong on a mob scaled to 4). {@link #velocityFor} and {@link #realVelocity}
 * do the conversion. Without Pehkui every answer is 1 and the conversions are the identity.
 *
 * <p>Safe on both sides and on any thread that may read the entity. The Pehkui bridge fails soft:
 * if its method goes missing after an update it is logged once and the scale reads 1.
 */
public final class EntityScale {
    private EntityScale() {}

    /**
     * Pehkui's {@code ScaleUtils.getMotionScale(Entity)}: exactly the factor its {@code Entity.move}
     * hook multiplies self-driven moves by, with its {@code scaledMotion} setting applied.
     */
    @Nullable
    private static final MethodHandle PEHKUI_MOTION = SoftDep.findStatic("pehkui",
            "virtuoel.pehkui.util.ScaleUtils", "getMotionScale", MethodType.methodType(float.class, Entity.class));
    private static final SoftDep.Guard PEHKUI_GUARD = new SoftDep.Guard("Camafy's Pehkui motion-scale bridge");

    /** Whether a size mod's motion scale is being read (Pehkui is installed and its bridge works). */
    public static boolean motionScaled() {
        return PEHKUI_MOTION != null && !PEHKUI_GUARD.tripped();
    }

    /**
     * How many blocks the entity really moves per block/tick of its own {@code deltaMovement}:
     * Pehkui's motion scale (1/16 for a mob shrunk to 1/16, 4 for one grown to 4), or 1 without
     * Pehkui, with its {@code scaledMotion} off, or for an entity it hasn't resized. Never 0, NaN or
     * negative.
     */
    public static double motion(Entity entity) {
        MethodHandle handle = PEHKUI_MOTION;
        if (handle == null || entity == null) return 1.0;
        float scale = PEHKUI_GUARD.call(() -> {
            try {
                return (float) handle.invokeExact(entity);
            } catch (RuntimeException | Error e) {
                throw e;
            } catch (Throwable t) {
                throw new IllegalStateException(t);
            }
        }, 1.0F);
        return scale > 0.0F && Float.isFinite(scale) ? scale : 1.0;
    }

    /**
     * The {@code deltaMovement} that moves {@code entity} by {@code worldVelocity} real blocks per
     * tick: {@code worldVelocity / motion(entity)}. Use it when setting a velocity meant as a real
     * speed; for a change, convert the change ({@code v + velocityFor(e, dv)}).
     */
    public static Vec3 velocityFor(Entity entity, Vec3 worldVelocity) {
        double m = motion(entity);
        return m == 1.0 ? worldVelocity : worldVelocity.scale(1.0 / m);
    }

    /** How fast {@code entity} really moves for its {@code velocity} ({@code deltaMovement}): {@code velocity * motion(entity)}. */
    public static Vec3 realVelocity(Entity entity, Vec3 velocity) {
        double m = motion(entity);
        return m == 1.0 ? velocity : velocity.scale(m);
    }

    // ------------------------------------------------------------------
    // Size
    // ------------------------------------------------------------------

    /**
     * The width of the entity's standing-pose box at its current size, over its type's normal
     * width ({@code EntityType.getDimensions}): 1 at normal size, 0.5 for most babies, Pehkui's
     * hitbox width scale for a resized entity. Crouching, swimming or sleeping don't change it.
     */
    public static double widthFactor(Entity entity) {
        double normal = entity.getType().getDimensions().width;
        return factor(standingWidth(entity), normal);
    }

    /** {@link #widthFactor} for height. */
    public static double heightFactor(Entity entity) {
        double normal = entity.getType().getDimensions().height;
        return factor(standingHeight(entity), normal);
    }

    /**
     * The entity's standing-pose width at its actual size. {@code getDimensions} follows real size
     * (babies, slime size, Pehkui); Forge's {@code EntityEvent.Size} can resize an entity beyond
     * what it reports, so the ratio between the actual box and the natural box of the current pose
     * is carried across.
     */
    public static double standingWidth(Entity entity) {
        EntityDimensions standing = entity.getDimensions(Pose.STANDING);
        // standing already: the natural box of its pose is the one just read (a size mod's getDimensions isn't free,
        // and Full Stop asks this for every moving entity every tick)
        EntityDimensions natural = entity.getPose() == Pose.STANDING ? standing : entity.getDimensions(entity.getPose());
        return carried(standing.width, natural.width, entity.getBbWidth());
    }

    /** {@link #standingWidth} for height. */
    public static double standingHeight(Entity entity) {
        EntityDimensions standing = entity.getDimensions(Pose.STANDING);
        EntityDimensions natural = entity.getPose() == Pose.STANDING ? standing : entity.getDimensions(entity.getPose());
        return carried(standing.height, natural.height, entity.getBbHeight());
    }

    private static double carried(double standing, double natural, double actual) {
        if (natural > 0.0 && actual > 0.0) {
            double scaled = standing * (actual / natural);
            if (Double.isFinite(scaled)) return scaled;
        }
        return standing;
    }

    private static double factor(double size, double normal) {
        if (!(normal > 0.0) || !(size > 0.0)) return 1.0;
        double f = size / normal;
        return Double.isFinite(f) ? f : 1.0;
    }
}
