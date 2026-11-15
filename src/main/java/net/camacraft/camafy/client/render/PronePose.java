package net.camacraft.camafy.client.render;

import net.camacraft.camafy.client.CamafyClientConfig;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.lang.reflect.Field;

/**
 * A player lying on land looks and aims along their view when seen from outside (0.1.106; client option
 * {@code compat.proneLooksAlongTheView}, {@code -Dcamafy.proneLooksAlongTheView=false} leaves the mixin out).
 *
 * <p>The game draws a crawling player (the swimming pose out of water: Go Prone's prone, or a player under a block) by
 * turning the whole body 90 degrees onto its front and then setting the head and arms as for a body that stands. The head
 * is fixed 45 degrees back from the body's line, so the face points 45 degrees into the ground whatever the player looks
 * at. Whatever poses the arms from the view does so in the body's own frame: a drawn bow follows that fixed head, and
 * Vic's Point Blank's third-person animations (through Player Animator) add the view's pitch and yaw to the head and
 * both arms of a standing pose, which on a body turned 90 degrees points the face and the gun straight into the ground
 * while the player aims level.</p>
 *
 * <p>Here, at the end of {@code PlayerModel.setupAnim}, after Player Animator has set its parts:</p>
 * <ul>
 *   <li>the <b>head</b> of a player lying on land is set to the view's pitch and yaw with the body's turn taken out, so
 *       the face points where the player looks (it lifts no further than {@value #HEAD_UP_LIMIT} degrees above level:
 *       past that the head would sink into the back);</li>
 *   <li>the <b>arms</b> of a player holding a Point Blank gun in the main hand (its third-person animations on) keep the
 *       pose the animation gave them with the body's turn taken out, their shoulders where the lying body has them, so
 *       the gun lies along the aim; with those animations off, and for a drawn bow or a loaded crossbow, the arms are
 *       set from the view as the game does for a standing body and turned the same way.</li>
 * </ul>
 *
 * <p>Nothing changes for a player in water (the body follows the view there), in the swim-to-stand blend the turn taken
 * out is the turn the body has, and the crawling arms of empty hands are the game's own. Every drawn player is treated
 * alike, the local one in third person and the others. Client render thread.</p>
 */
public final class PronePose {
    /** How far above level the head lifts, in degrees. */
    private static final float HEAD_UP_LIMIT = 35.0F;
    private static final float HALF_PI = Mth.HALF_PI;
    private static final float TO_RAD = (float) (Math.PI / 180.0);

    private static final Quaternionf Q = new Quaternionf();
    private static final Vector3f EULER = new Vector3f();
    private static final Vector3f OFFSET = new Vector3f();

    private static boolean lookedForPointBlank;
    private static Class<?> gunItem;
    private static Field thirdPersonAnimations;

    private PronePose() {}

    /** From {@code PlayerModelPronePoseMixin}: the end of {@code PlayerModel.setupAnim}. */
    public static void apply(PlayerModel<?> model, LivingEntity entity, float netHeadYaw, float headPitch) {
        float swim = model.swimAmount;
        if (swim <= 0.0F || !(entity instanceof Player player)) return;
        if (!player.isVisuallySwimming() || player.isFallFlying()) return;
        if (!CamafyClientConfig.proneLooksAlongTheView() || "false".equals(System.getProperty("camafy.proneLooksAlongTheView"))) return;
        // in water the body itself is turned by the view (LivingEntityRenderer.setupRotations): the game's own pose
        if (player.isInWater() || player.isInFluidType((type, height) -> player.canSwimInFluidType(type))) return;

        float turn = swim * HALF_PI; // how far the body is laid down, as PlayerRenderer.setupRotations turns it
        float yaw = netHeadYaw * TO_RAD;
        float pitch = headPitch * TO_RAD;

        // the head: the view's yaw and pitch as on a standing body, with the body's turn taken out
        float headUp = Math.max(pitch, -HEAD_UP_LIMIT * TO_RAD);
        Q.rotationX(-turn).rotateY(yaw).rotateX(headUp);
        set(model.head, Q);
        unturnPivot(model.head, 0.0F, 0.0F, 0.0F, turn);
        model.hat.copyFrom(model.head);

        boolean gun = isPointBlankGun(player.getMainHandItem().getItem());
        boolean right = model.rightArmPose == HumanoidModel.ArmPose.BOW_AND_ARROW;
        boolean left = !right && model.leftArmPose == HumanoidModel.ArmPose.BOW_AND_ARROW;
        boolean crossbowRight = model.rightArmPose == HumanoidModel.ArmPose.CROSSBOW_HOLD;
        boolean crossbowLeft = !crossbowRight && model.leftArmPose == HumanoidModel.ArmPose.CROSSBOW_HOLD;
        if (gun && pointBlankAnimates()) {
            // Point Blank's animation is a standing pose with the view added: keep it, the body's turn taken out
            unturn(model.rightArm, turn);
            unturn(model.leftArm, turn);
            unturnPivot(model.rightArm, -5.0F, 2.0F, 0.0F, turn);
            unturnPivot(model.leftArm, 5.0F, 2.0F, 0.0F, turn);
        } else if (right || left) {
            // the game's bow pose (Point Blank's own while aiming with its animations off) from the view, not the fixed head
            aim(model.rightArm, turn, -HALF_PI + pitch, -0.1F + yaw - (left ? 0.4F : 0.0F));
            aim(model.leftArm, turn, -HALF_PI + pitch, 0.1F + yaw + (right ? 0.4F : 0.0F));
        } else if (crossbowRight || crossbowLeft) {
            ModelPart holding = crossbowRight ? model.rightArm : model.leftArm;
            ModelPart other = crossbowRight ? model.leftArm : model.rightArm;
            float side = crossbowRight ? 1.0F : -1.0F;
            aim(holding, turn, -HALF_PI + pitch + 0.1F, -0.3F * side + yaw);
            aim(other, turn, -1.5F + pitch, 0.6F * side + yaw);
        } else {
            return;
        }
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
    }

    /** The part as a standing body would have it (x and y turns), then the body's turn taken out. */
    private static void aim(ModelPart part, float turn, float x, float y) {
        Q.rotationX(-turn).rotateY(y).rotateX(x);
        set(part, Q);
    }

    /** The part's own turn, with the body's taken out in front of it. */
    private static void unturn(ModelPart part, float turn) {
        Q.rotationX(-turn).rotateZ(part.zRot).rotateY(part.yRot).rotateX(part.xRot);
        set(part, Q);
    }

    /** What an animation moved the part's joint by, from where the game puts it, turned back with the part. */
    private static void unturnPivot(ModelPart part, float x, float y, float z, float turn) {
        OFFSET.set(part.x - x, part.y - y, part.z - z);
        if (OFFSET.lengthSquared() < 1.0e-6F) return;
        OFFSET.rotateX(-turn);
        part.x = x + OFFSET.x;
        part.y = y + OFFSET.y;
        part.z = z + OFFSET.z;
    }

    /** A model part turns as Rz Ry Rx (ModelPart.translateAndRotate). */
    private static void set(ModelPart part, Quaternionf q) {
        q.getEulerAnglesZYX(EULER);
        part.xRot = EULER.x;
        part.yRot = EULER.y;
        part.zRot = EULER.z;
    }

    private static boolean isPointBlankGun(Item item) {
        lookForPointBlank();
        return gunItem != null && gunItem.isInstance(item);
    }

    /** Whether Point Blank poses the body with its third-person animations (its config; on unless it says otherwise). */
    private static boolean pointBlankAnimates() {
        if (thirdPersonAnimations == null) return false;
        try {
            return thirdPersonAnimations.getBoolean(null);
        } catch (IllegalAccessException | RuntimeException e) {
            return false;
        }
    }

    private static void lookForPointBlank() {
        if (lookedForPointBlank) return;
        lookedForPointBlank = true;
        if (!net.camacraft.camafy.compat.ModPresence.isLoaded("pointblank")) return;
        try {
            gunItem = Class.forName("com.vicmatskiv.pointblank.item.GunItem");
            // its animations need Player Animator; without it Point Blank falls back to the bow pose while aiming
            if (net.camacraft.camafy.compat.ModPresence.isLoaded("playeranimator")) {
                thirdPersonAnimations = Class.forName("com.vicmatskiv.pointblank.Config").getField("thirdPersonAnimationsEnabled");
            }
        } catch (ReflectiveOperationException | LinkageError e) {
            net.camacraft.camafy.Camafy.LOGGER.info("Point Blank's gun class or config was not where Camafy looks: a prone player's gun arms stay as Point Blank sets them ({})", e.toString());
        }
    }
}
