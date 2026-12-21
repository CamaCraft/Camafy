package net.camacraft.camafy.client.restraint;

import net.camacraft.camafy.restraint.BoundPlayers;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * A bound player's arms (0.1.158, {@link BoundPlayers}): at the end of {@code PlayerModel.setupAnim}, after the game's
 * own pose and after Player Animator's (Better Combat, Iron's Spells, Emotecraft), both arms are set to hang together
 * behind the back, the hands crossed at the small of it, or held together in front at the belt; leaning with the body
 * when crouching. Whatever swing or hold the arms had is gone; the legs, the head and the body stay the game's. The
 * sleeves follow the arms. Every drawn player alike, the local one in third person and the others. Render thread.
 */
public final class BoundPose {
    /** Behind: the arms back by this much (radians), and in toward the spine. */
    private static final float BEHIND_BACK = 0.5F, BEHIND_IN = 0.45F;
    /** In front: the arms forward by this much, and in toward the belt. */
    private static final float FRONT_FORWARD = -0.55F, FRONT_IN = 0.4F;
    /** How far the arms lean with a crouching body (the game's own crouch adds this). */
    private static final float CROUCH_LEAN = 0.4F;

    private BoundPose() {}

    /** From {@code PlayerModelBoundPoseMixin}: the end of {@code PlayerModel.setupAnim}. */
    public static void apply(PlayerModel<?> model, LivingEntity entity) {
        if (!(entity instanceof Player player)) return;
        BoundPlayers.Binding b = BoundPlayers.of(player);
        if (b == null) return;
        float lean = model.crouching ? CROUCH_LEAN : 0.0F;
        boolean behind = b.hands() == BoundPlayers.Hands.BEHIND;
        float x = (behind ? BEHIND_BACK : FRONT_FORWARD) + lean;
        float in = behind ? BEHIND_IN : FRONT_IN;
        model.rightArm.xRot = x;
        model.rightArm.yRot = 0.0F;
        model.rightArm.zRot = -in;
        model.leftArm.xRot = x;
        model.leftArm.yRot = 0.0F;
        model.leftArm.zRot = in;
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
    }
}
