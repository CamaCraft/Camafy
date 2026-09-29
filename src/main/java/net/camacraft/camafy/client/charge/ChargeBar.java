package net.camacraft.camafy.client.charge;

import net.camacraft.camafy.client.gui.hud.HudBar;
import net.camacraft.camafy.util.anim.Easing;
import net.minecraft.client.gui.GuiGraphics;

/**
 * The charge bar of a held charge, one look for every mod: Better Toss's throws and Nice Catch's
 * rod casts. It sweeps up and back down while the button is held (or fills once, for a mod that
 * offers that), and is drawn in the XP bar's frame with the bevel of vanilla's bar.
 *
 * <p>The bar is drawn where the mod's {@link net.camacraft.camafy.client.gui.hud.XpBarSlot
 * XpBarSlot} claim is told to draw: claim the slot as usual and call {@link #draw} from the
 * claim's {@code render}, with the mod's own colour and hints around it. How strained the hold
 * is ({@link net.camacraft.camafy.charge.HoldStrain HoldStrain}) shows on the hand
 * ({@link HandTremor}); {@link #tremble} is there for a mod that also wants the bar to shiver.
 */
public final class ChargeBar {
    private ChargeBar() {}

    /**
     * The sweeping bar, 0..1: up over {@code sweepTicks} of charging, back down over the next
     * {@code sweepTicks}, and so on, so the power is in when the button is let go. {@code ticks}
     * counts from the start of the charge, partial tick included. Both mods' 30-tick sweep.
     */
    public static float oscillate(float ticks, int sweepTicks) {
        return Easing.pingPong(ticks / Math.max(1, sweepTicks));
    }

    /** Fills once over {@code sweepTicks}, then stays full (Better Toss's RAMP mode). */
    public static float ramp(float ticks, int sweepTicks) {
        return Math.min(1.0F, ticks / Math.max(1, sweepTicks));
    }

    /** The bar at {@code value} (0..1) in {@code color}: the XP bar's empty frame, then the bevelled fill. */
    public static void draw(GuiGraphics graphics, int x, int y, float value, int color) {
        draw(graphics, x, y, value, 1.0F, color);
    }

    /**
     * The bar with only its first {@code reach} (0..1) usable: the rest is shaded, with an edge at
     * the limit, and the fill covers {@code value * reach}. Better Toss's heavy stacks, which can't
     * be flung at full power. A {@code reach} of 1 or more is the plain bar.
     */
    public static void draw(GuiGraphics graphics, int x, int y, float value, float reach, int color) {
        HudBar.background(graphics, x, y, HudBar.Style.XP_BEVEL);
        HudBar.cap(graphics, x, y, reach, color);
        HudBar.fill(graphics, x, y, value * Math.min(reach, 1.0F), color, HudBar.Style.XP_BEVEL);
    }

    /**
     * A quick sideways shiver of a pixel either way for a strained hold, to add to the bar's x; 0
     * while {@code strain} is 0, and only now and then at low strain. {@code t} is a clock in ticks
     * (the hold time is fine).
     */
    public static int tremble(double t, float strain) {
        if (!(strain > 0.0F)) return 0;
        return HudBar.jitter(t, 1.9D, 1.5D, Math.min(strain, 1.0F));
    }
}
