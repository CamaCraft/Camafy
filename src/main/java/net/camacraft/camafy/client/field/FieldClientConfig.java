package net.camacraft.camafy.client.field;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.List;
import java.util.Locale;

/**
 * The {@code [fields]} section of {@code camafy-client.toml}: how this client draws the fields a server shows it.
 * Read live. Since 0.1.100.
 */
public final class FieldClientConfig {
    /** How finely a field's wall is cut and how far its stripes reach. */
    public enum Detail { FULL, LOW }

    private static ForgeConfigSpec.EnumValue<Detail> DETAIL;
    private static ForgeConfigSpec.BooleanValue SCREEN_TINT;
    private static ForgeConfigSpec.DoubleValue OPACITY;
    private static ForgeConfigSpec.ConfigValue<List<? extends String>> PACKS_WITHOUT_DEPTH;
    private static final List<String> DEFAULT_PACKS_WITHOUT_DEPTH = List.of("HRR");

    private FieldClientConfig() {}

    /** Defines the section on Camafy's client spec. Called once while {@code CamafyClientConfig} builds it. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Fields a server shows (a minigame's shrinking zone, a safe area): an animated wall in the world.").push("fields");
        DETAIL = b.comment("FULL: the wall in short pieces near you and drifting stripes up to about 56 blocks away.",
                        "LOW: longer pieces, fewer rows and stripes only up to about 32 blocks, for a slow graphics card.")
                .defineEnum("detail", Detail.FULL);
        SCREEN_TINT = b.comment("A soft tint over the screen while you are on the wrong side of a field that asks for one",
                        "(outside a minigame's zone).")
                .define("screenTint", true);
        OPACITY = b.comment("How strongly walls and tints are drawn, from 0.25 (faint) to 1 (as the server asks).")
                .defineInRange("opacity", 1.0, 0.25, 1.0);
        PACKS_WITHOUT_DEPTH = b.comment("Shader packs under which walls are drawn over everything instead of hidden by terrain: a part of the",
                        "pack's name, in any case. For packs that draw the world smaller than the window and enlarge it",
                        "(SEUS PTGI HRR): the world's depth is then not where the wall is drawn, and terrain would hide the",
                        "wrong parts of it.")
                .defineListAllowEmpty(List.of("shaderPacksWithoutWorldDepth"), () -> DEFAULT_PACKS_WITHOUT_DEPTH, o -> o instanceof String);
        b.pop();
    }

    /** {@code fields.detail} (default FULL). */
    public static Detail detail() {
        return DETAIL == null ? Detail.FULL : ConfigUtil.getOr(DETAIL, Detail.FULL);
    }

    /** {@code fields.screenTint} (default true). */
    public static boolean screenTint() {
        return SCREEN_TINT == null || ConfigUtil.getOr(SCREEN_TINT, true);
    }

    /**
     * Whether terrain hides walls under the shader pack of this name: false for a pack named in
     * {@code fields.shaderPacksWithoutWorldDepth} (default: names holding "HRR"). Since 0.1.103.
     */
    public static boolean packHasWorldDepth(String packName) {
        List<? extends String> parts = PACKS_WITHOUT_DEPTH == null ? DEFAULT_PACKS_WITHOUT_DEPTH : ConfigUtil.getOr(PACKS_WITHOUT_DEPTH, DEFAULT_PACKS_WITHOUT_DEPTH);
        if (packName == null || packName.isEmpty() || parts == null) return true;
        String name = packName.toLowerCase(Locale.ROOT);
        for (String part : parts) {
            if (part != null && !part.isBlank() && name.contains(part.trim().toLowerCase(Locale.ROOT))) return false;
        }
        return true;
    }

    /** {@code fields.opacity} (default 1). */
    public static float opacity() {
        double v = OPACITY == null ? 1.0 : ConfigUtil.getOr(OPACITY, 1.0);
        return (float) Math.max(0.25, Math.min(1.0, v));
    }
}
