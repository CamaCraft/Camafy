package net.camacraft.camafy.liquid.coating;

import net.camacraft.camafy.liquid.LiquidProperties;

/**
 * The coat a body carries right now: the liquid it was in, how many ticks of it are left, and how many a full coat
 * of that liquid has. See {@link Coatings}.
 *
 * @since 0.1.33
 */
public record Coating(LiquidProperties liquid, int ticks, int maxTicks) {

    /** What the liquid's coat does ({@link LiquidProperties#coat()}). */
    public LiquidProperties.Coat coat() {
        return liquid.coat();
    }

    /** How much of a full coat is left, 0..1. */
    public float strength() {
        return maxTicks <= 0 ? 0.0F : Math.min(1.0F, ticks / (float) maxTicks);
    }

    /** The coat burns: the body catches from fire near it and burns until the coat is gone. */
    public boolean flammable() {
        return liquid.coat().burns();
    }

    /** The coat's flammability, 0..100 (vanilla's block scale). */
    public int flammability() {
        return liquid.coat().flammability();
    }

    /** The coat is wet: it puts the body's fire out and keeps it from catching. */
    public boolean wet() {
        return liquid.coat().wet();
    }
}
