package net.camacraft.camafy.compat.smoothmovement;

import net.camacraft.camafy.compat.gravity.FrameKind;
import net.camacraft.camafy.compat.gravity.Gravity;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;

/**
 * A dropped item's velocity from the server stays right under a turned gravity with Smooth Movement (0.1.134, patch
 * {@code smooth_movement_item_gravity}).
 *
 * <p>The server sends an entity's velocity in world axes; a gravity mod that keeps {@code deltaMovement} in the
 * entity's own frame (Gravity Unbound) turns it into that frame where the client takes it, at the head of
 * {@code Entity.lerpMotion}. Smooth Movement 3.x gives {@code ItemEntity} a {@code lerpMotion} of its own on the
 * client (its item smoothing: velocity updates are left out while the server lags), which writes the packet's values
 * straight into {@code deltaMovement} and never reaches {@code Entity}'s. Under default gravity the two are the same
 * numbers; in a gravity core's or plating's turned field the item was sent off along the wrong axis every time the
 * server told its velocity, then pulled back by the next position.
 *
 * <p>{@link #takeMotion}, asked at the head of Smooth Movement's {@code ItemEntity.lerpMotion}: an item whose movement
 * frame is turned takes the velocity through {@link Gravity#setWorldVelocity}, as every other entity does, and Smooth
 * Movement's own handling is skipped for that packet; an item under default gravity is left to Smooth Movement
 * untouched. Client only, applied only with Smooth Movement 3.x ({@code CamafyMixinPlugin});
 * {@code -Dcamafy.smoothMovementItemGravity=false} keeps the mixin out.
 */
public final class SmoothMovementItems {
    public static final String PATCH = "smooth_movement_item_gravity";
    private static volatile long taken;

    private SmoothMovementItems() {
    }

    /** Whether the velocity was written here (the item's frame is turned): the caller then skips Smooth Movement's own. */
    public static boolean takeMotion(ItemEntity item, double x, double y, double z) {
        if (!Patches.isOn(PATCH) || !Gravity.available() || Gravity.isDefault(item, FrameKind.MOVEMENT)) return false;
        Gravity.setWorldVelocity(item, new Vec3(x, y, z));
        taken++;
        return true;
    }

    /** For tests: how many velocity packets were taken for items under a turned gravity. */
    public static long taken() {
        return taken;
    }
}
