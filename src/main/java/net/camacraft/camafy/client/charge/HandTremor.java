package net.camacraft.camafy.client.charge;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.world.entity.HumanoidArm;

/**
 * The tremble of a hand that has held a charge too long, drawn on the first-person item: steady
 * while {@link net.camacraft.camafy.charge.HoldStrain HoldStrain} is 0, then a slow unsteady drift
 * that a faster shake grows into as the strain climbs, like the spear held out too long in newer
 * Minecraft. The item moves a few millimetres and turns a degree or two about the hand, so a long
 * item (a rod, a trident) wobbles at the tip while a snowball mostly jiggles in place.
 *
 * <p>{@code amount} is the strain times the player's strength setting (1 is the intended look,
 * 0 or less draws nothing). {@code t} is any smooth clock in ticks, partial ticks included; the
 * hold time ({@code chargeTicks + partialTick}) is a good one.
 *
 * <p><b>First person</b>, from a {@code RenderHandEvent} listener, after the mod's own pose for
 * that hand: {@link #apply}, or {@link #offset} then {@link Offset#applyTo}. Vanilla renders both
 * hands on one pose stack without a push between them, so a mod that already undoes its main-hand
 * transforms before the off hand draws (Better Toss) undoes this too with {@link Offset#undo}.
 * On a pose that is already at the hand (a mod drawing the item itself), use
 * {@link Offset#applyAtHand}.
 *
 * <p><b>Third person</b> (a model arm), use {@link #wave} for a matching signal in -1..1 and add a
 * small angle of it to the arm; keep it off the model when it would fight another mod's pose.
 *
 * <p>Client only, render thread; nothing here keeps state.
 */
public final class HandTremor {
    /**
     * Where vanilla holds a first-person item, relative to the camera, before swing and equip
     * ({@code ItemInHandRenderer.applyItemArmTransform}); x is mirrored for the left hand. The
     * tremble turns about this point.
     */
    public static final float HAND_X = 0.56F;
    public static final float HAND_Y = -0.52F;
    public static final float HAND_Z = -0.72F;

    /** {@link #wave} channels. */
    public static final int X = 0, Y = 1, Z = 2, PITCH = 3, YAW = 4, ROLL = 5;
    private static final int CHANNELS = 6;

    // Peaks at amount 1 (the waves peak a little below these). The vanilla bow's full-draw shake
    // is 0.004 blocks up and down; a hold that has gone on too long is about twice as shaky.
    private static final float MOVE_X = 0.007F;
    private static final float MOVE_Y = 0.007F;
    private static final float MOVE_Z = 0.003F;
    private static final float TURN_PITCH = 1.8F;
    private static final float TURN_YAW = 1.0F;
    private static final float TURN_ROLL = 1.4F;

    // Per channel, in radians per tick: a slow sway (about 1 and 2 Hz) and a fast shake (about 5
    // and 8 Hz). No two frequencies share a simple ratio, so the motion never settles into a loop.
    private static final double[] SWAY_A = {0.31, 0.37, 0.29, 0.41, 0.34, 0.39};
    private static final double[] SWAY_B = {0.63, 0.71, 0.58, 0.77, 0.67, 0.55};
    private static final double[] SHAKE_A = {1.63, 1.87, 1.71, 1.94, 1.58, 1.79};
    private static final double[] SHAKE_B = {2.51, 2.73, 2.39, 2.87, 2.62, 2.44};
    private static final double[] PHASE = {0.0, 1.7, 3.1, 4.6, 2.3, 5.4};

    private HandTremor() {}

    /**
     * The tremble signal on one channel ({@link #X} .. {@link #ROLL}; other numbers wrap), about
     * {@code -amount .. amount}. Below {@code amount} 1 the slow sway leads and the fast shake
     * grows in with the amount; at 1 and above they are mixed 55:45.
     */
    public static float wave(double t, int channel, float amount) {
        if (!(amount > 0.0F)) return 0.0F;
        int c = Math.floorMod(channel, CHANNELS);
        double p = PHASE[c];
        double sway = Math.sin(t * SWAY_A[c] + p) * 0.65 + Math.sin(t * SWAY_B[c] + p * 1.9) * 0.35;
        double shake = Math.sin(t * SHAKE_A[c] + p * 0.7) * 0.6 + Math.sin(t * SHAKE_B[c] + p * 2.3) * 0.4;
        double onset = Math.min(1.0F, amount);
        return (float) (amount * (0.55 * sway + 0.45 * onset * shake));
    }

    /** The first-person tremble for {@code amount} at {@code t}, mirrored for the left hand. */
    public static Offset offset(float amount, double t, HumanoidArm arm) {
        if (!(amount > 0.0F)) return Offset.NONE;
        float side = arm == HumanoidArm.LEFT ? -1.0F : 1.0F;
        return new Offset(side,
                side * MOVE_X * wave(t, X, amount),
                MOVE_Y * wave(t, Y, amount),
                MOVE_Z * wave(t, Z, amount),
                TURN_PITCH * wave(t, PITCH, amount),
                side * TURN_YAW * wave(t, YAW, amount),
                side * TURN_ROLL * wave(t, ROLL, amount));
    }

    /** {@link #offset} applied straight to a first-person hand's pose (camera frame, see the class notes). */
    public static void apply(PoseStack pose, float amount, double t, HumanoidArm arm) {
        offset(amount, t, arm).applyTo(pose);
    }

    /**
     * One frame's tremble: a move in blocks and a turn in degrees (pitch about x, yaw about y,
     * roll about z, applied in that order) about the hand. {@code side} is 1 for the right hand
     * and -1 for the left.
     */
    public record Offset(float side, float x, float y, float z, float pitch, float yaw, float roll) {
        /** No tremble: every method does nothing. */
        public static final Offset NONE = new Offset(1.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F);

        public boolean isNone() {
            return x == 0.0F && y == 0.0F && z == 0.0F && pitch == 0.0F && yaw == 0.0F && roll == 0.0F;
        }

        /**
         * On a pose at the camera, the way a {@code RenderHandEvent} hands it over (vanilla then
         * moves to the hand): moves the hand and turns it about {@link #HAND_X}, {@link #HAND_Y},
         * {@link #HAND_Z}.
         */
        public void applyTo(PoseStack pose) {
            if (isNone()) return;
            float px = side * HAND_X;
            pose.translate(px + x, HAND_Y + y, HAND_Z + z);
            turn(pose);
            pose.translate(-px, -HAND_Y, -HAND_Z);
        }

        /** Exactly reverses {@link #applyTo} on the same pose. */
        public void undo(PoseStack pose) {
            if (isNone()) return;
            float px = side * HAND_X;
            pose.translate(px, HAND_Y, HAND_Z);
            pose.mulPose(Axis.ZP.rotationDegrees(-roll));
            pose.mulPose(Axis.YP.rotationDegrees(-yaw));
            pose.mulPose(Axis.XP.rotationDegrees(-pitch));
            pose.translate(-px - x, -HAND_Y - y, -HAND_Z - z);
        }

        /** On a pose that is already at the hand (a mod drawing the held item itself): moves and turns it there. */
        public void applyAtHand(PoseStack pose) {
            if (isNone()) return;
            pose.translate(x, y, z);
            turn(pose);
        }

        private void turn(PoseStack pose) {
            pose.mulPose(Axis.XP.rotationDegrees(pitch));
            pose.mulPose(Axis.YP.rotationDegrees(yaw));
            pose.mulPose(Axis.ZP.rotationDegrees(roll));
        }
    }
}
