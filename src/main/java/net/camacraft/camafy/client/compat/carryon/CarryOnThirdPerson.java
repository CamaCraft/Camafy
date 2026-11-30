package net.camacraft.camafy.client.compat.carryon;

import net.minecraft.world.entity.Entity;

/**
 * What a player carries with Carry On, drawn in the carrier's arms in third person (patch
 * {@code carry_on_third_person}, 0.1.138; switch {@code -Dcamafy.carryOnThirdPerson=false}, read each frame so a test
 * can flip it; the hook is {@code mixin.client.carryon.CarryRenderHelperSettleMixin}).
 *
 * <p>Carry On draws a carried mob in third person from a copy made from its saved data each frame, placed by its own
 * pose stack and handed to the entity dispatcher at (0, 0, 0) with a partial tick of 0; before that it sets the copy's
 * {@code xo} and {@code yo} to 0 (and leaves {@code zo}). Gravity Unbound shifts every entity's render position by
 * {@code (1 - partialTick) * (xo - xOld)} on each axis (Valkyrien Skies' ride delta for entities on ships, zero for
 * every entity the game moves, whose two bases are written together). For Carry On's copy that came to minus its own
 * x and y: the pig a player carried in the pack was drawn 42 blocks above and 7 behind the camera, out of sight
 * (harness {@code carry_render}: the framebuffer, the level's pose stack and the camera were all right). First person
 * was untouched because Carry On doesn't zero those fields there. Once Carry On has placed its copy, its old position
 * is set to its current one, so a shift by their difference leaves it where Carry On put it: the same place on screen
 * as with Carry On alone. Carry On holds a small mob at the carrier's chest, so seen from straight behind at a shallow
 * angle a pig stays hidden behind the carrier's own body, with or without Gravity Unbound; it shows from the front,
 * from above and through an invisible carrier. Only with Carry On 2.1.x and Gravity Unbound
 * ({@code CamafyMixinPlugin}). Cost: three field writes per carried mob per frame.
 */
public final class CarryOnThirdPerson {
    /** Carried mobs settled so far (for the harness). */
    public static int settled;

    private CarryOnThirdPerson() {}

    /** Right after Carry On placed {@code carried} for its third-person draw. */
    public static void settle(Entity carried) {
        if (carried == null || "false".equals(System.getProperty("camafy.carryOnThirdPerson"))) return;
        carried.xOld = carried.xo;
        carried.yOld = carried.yo;
        carried.zOld = carried.zo;
        settled++;
    }
}
