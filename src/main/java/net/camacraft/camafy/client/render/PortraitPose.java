package net.camacraft.camafy.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Puts a GUI portrait's pose back where its screen asked for it. Internal: called by Camafy's
 * client mixin on {@code EntityRenderDispatcher.render}, right before the entity's renderer runs.
 *
 * <p>{@code EntityRenderDispatcher.render} pushes one pose for the entity (its "slot") on top of
 * the caller's pose and translates it to the entity's render position. For an entity seated on a
 * Valkyrien Skies ship, VS replaces that slot with the seat's world placement turned by the ship,
 * which is right in the world and wrong in the inventory: the paper doll swung out of its frame.
 * Other mods then push their own poses on top of the slot (Pehkui pushes two, scaled), so the top
 * of the stack is {@code slot × whatever they added}.
 *
 * <p>This rewrites the slot to vanilla's pose ({@code parent × translate(position)}) and carries
 * everything stacked above it along: each of those entries is left-multiplied by
 * {@code vanilla × slot⁻¹}, which keeps what the other mods added (a Pehkui scale) and drops only
 * the ship transform. Matrices are changed in place; nothing is pushed or popped, so the stack's
 * depth, and every other mod's later pops, are untouched.
 *
 * @since 0.1.4
 */
public final class PortraitPose {
    /** Matrices this close are the same pose (a portrait's matrices hold GUI pixels, ~1e2). */
    private static final float SAME = 1.0E-5F;

    private PortraitPose() {}

    /**
     * Restores vanilla's pose for the entity being drawn, when something replaced it.
     *
     * @param poses           the pose stack's entries, bottom first
     * @param parent          the entry that was on top when the dispatcher was called
     * @param x               the entity's render position plus its renderer's offset, as vanilla
     *                        translates the slot
     * @param y               see {@code x}
     * @param z               see {@code x}
     * @param shipTransformed asked only when the slot differs from vanilla's: whether the change
     *                        is Valkyrien Skies' ship transform (only that is undone)
     * @return whether the pose was changed
     */
    public static boolean restore(Deque<PoseStack.Pose> poses, PoseStack.Pose parent, double x, double y, double z,
                                  BooleanSupplier shipTransformed) {
        // The entries above the parent, top first.
        List<PoseStack.Pose> above = new ArrayList<>(4);
        boolean found = false;
        for (Iterator<PoseStack.Pose> it = poses.descendingIterator(); it.hasNext(); ) {
            PoseStack.Pose pose = it.next();
            if (pose == parent) {
                found = true;
                break;
            }
            above.add(pose);
        }
        if (!found || above.isEmpty()) return false;
        PoseStack.Pose slot = above.get(above.size() - 1);

        // What vanilla put in the slot: PoseStack.translate(double...) casts to float first.
        Matrix4f vanilla = new Matrix4f(parent.pose()).translate((float) x, (float) y, (float) z);
        Matrix3f vanillaNormal = new Matrix3f(parent.normal());
        if (slot.pose().equals(vanilla, SAME) && slot.normal().equals(vanillaNormal, SAME)) return false;
        if (!shipTransformed.getAsBoolean()) return false;

        // fix = vanilla × slot⁻¹, so fix × slot = vanilla and fix × (slot × added) = vanilla × added.
        Matrix4f fix = new Matrix4f(slot.pose()).invert();
        Matrix3f fixNormal = new Matrix3f(slot.normal()).invert();
        if (!fix.isFinite() || !fixNormal.isFinite()) return false;
        fix.mulLocal(vanilla);
        fixNormal.mulLocal(vanillaNormal);
        for (PoseStack.Pose pose : above) {
            pose.pose().mulLocal(fix);
            pose.normal().mulLocal(fixNormal);
        }
        return true;
    }
}
