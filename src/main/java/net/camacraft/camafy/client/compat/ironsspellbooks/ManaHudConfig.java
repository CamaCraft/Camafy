package net.camacraft.camafy.client.compat.ironsspellbooks;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * The {@code [manaHud]} section of {@code camafy-client.toml}: how this player sees Iron's Spells 'n Spellbooks' mana
 * (patch {@code irons_mana_hud}). Read live.
 *
 * @since 0.1.139
 */
public final class ManaHudConfig {
    /** How the mana is shown. */
    public enum Style {
        /** Ten mana orbs above the hunger row, as the game's own hearts, hunger and thirst. */
        ORBS,
        /** A thin arc on the left of the crosshair. */
        RING,
        /** A bar in the experience bar's place while it matters (the level comes back when it fades). */
        BAR,
        /** Iron's own mana bar, as its client settings place it. */
        IRONS
    }

    /** When it is shown. */
    public enum Show {
        /**
         * Only while magic is used: a cast or a channelled spell, Iron's spell wheel open or the spell bar's selection
         * changed, mana just spent, or a staff, scroll or other spell item in a hand (not the spell book worn in its
         * slot); then it fades, full or not.
         */
        MAGIC,
        /** While a hand holds a magic item, during a cast, while mana isn't full (Iron's own rule), and after. */
        CONTEXTUAL,
        /** Always (in survival and adventure). */
        ALWAYS
    }

    /** How a partly full orb is drawn. */
    public enum OrbFill {
        /** Whole and half orbs, as the game's hearts and hunger: the half on the side of the full ones. */
        HALVES,
        /** Filled from the bottom to the level, inside the orb's round outline, with a bright surface line. */
        LEVEL
    }

    /** The section's settings version: 2 since the {@code show} default became {@code MAGIC}. */
    static final int CURRENT_VERSION = 2;

    private static ForgeConfigSpec.EnumValue<Style> STYLE;
    private static ForgeConfigSpec.EnumValue<Show> SHOW;
    private static ForgeConfigSpec.EnumValue<OrbFill> ORB_FILL;
    private static ForgeConfigSpec.BooleanValue SPELL_COST;
    private static ForgeConfigSpec.IntValue VERSION;

    private ManaHudConfig() {}

    /** Defines the section on Camafy's client spec. Called once while {@code CamafyClientConfig} builds it. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Iron's Spells 'n Spellbooks' mana on the HUD (Camafy patch irons_mana_hud).").push("manaHud");
        STYLE = b.comment(
                        "ORBS: ten mana orbs above the hunger row. RING: a thin arc on the left of the crosshair.",
                        "BAR: a bar in the experience bar's place while it matters. IRONS: Iron's own mana bar.")
                .defineEnum("style", Style.ORBS);
        SHOW = b.comment(
                        "MAGIC: only while you use magic (casting, the spell wheel or a new spell picked, mana just spent,",
                        "a staff or scroll in hand), then it fades even when your mana isn't full.",
                        "CONTEXTUAL: also while your mana isn't full. ALWAYS: all the time.")
                .defineEnum("show", Show.MAGIC);
        ORB_FILL = b.comment("HALVES: a partly full orb shows as a whole or half orb, as hearts do. LEVEL: filled to its level.")
                .defineEnum("orbFill", OrbFill.HALVES);
        SPELL_COST = b.comment("Mark the part of your mana the selected spell would take (red when it is more than you have).")
                .define("spellCost", true);
        VERSION = b.comment("Which defaults this section was written with (moved forward on its own; leave it).")
                .defineInRange("configVersion", 1, 1, 1000);
        b.pop();
    }

    public static Style style() {
        return STYLE == null ? Style.ORBS : ConfigUtil.getOr(STYLE, Style.ORBS);
    }

    public static Show show() {
        return SHOW == null ? Show.MAGIC : ConfigUtil.getOr(SHOW, Show.MAGIC);
    }

    public static OrbFill orbFill() {
        return ORB_FILL == null ? OrbFill.HALVES : ConfigUtil.getOr(ORB_FILL, OrbFill.HALVES);
    }

    public static boolean spellCost() {
        return SPELL_COST == null || ConfigUtil.getOr(SPELL_COST, true);
    }

    /** Sets the style (saved to the file). */
    public static void setStyle(Style style) {
        if (STYLE != null) STYLE.set(style);
    }

    /** Sets when it is shown (saved to the file). */
    public static void setShow(Show show) {
        if (SHOW != null) SHOW.set(show);
    }

    /** Sets how a partly full orb is drawn (saved to the file). */
    public static void setOrbFill(OrbFill fill) {
        if (ORB_FILL != null) ORB_FILL.set(fill);
    }

    /**
     * Moves a file written with older defaults forward (once, when camafy-client.toml loads): a {@code show} still on
     * the first default, {@code CONTEXTUAL}, becomes {@code MAGIC}. A file without the version key is from before it.
     *
     * @return the version the file had, or -1 when it was current
     */
    static int migrate() {
        if (VERSION == null || SHOW == null) return -1;
        int from = VERSION.get();
        if (from >= CURRENT_VERSION) return -1;
        if (from < 2 && SHOW.get() == Show.CONTEXTUAL) SHOW.set(Show.MAGIC);
        VERSION.set(CURRENT_VERSION);
        return from;
    }
}
