package net.camacraft.camafy.util.anim;

/**
 * Named easing curves over {@code t} in [0, 1] (clamped). The set Binders exposes in its
 * config, so its enum can map straight onto this one.
 */
public enum Ease {
    LINEAR,
    EASE_IN_SINE, EASE_OUT_SINE, EASE_IN_OUT_SINE,
    EASE_IN_QUAD, EASE_OUT_QUAD, EASE_IN_OUT_QUAD,
    EASE_IN_CUBIC, EASE_OUT_CUBIC, EASE_IN_OUT_CUBIC,
    EASE_IN_BACK, EASE_OUT_BACK, EASE_IN_OUT_BACK,
    EASE_OUT_ELASTIC;

    private static final float BACK_OVERSHOOT = 1.70158F;

    public float apply(float t) {
        if (t <= 0.0F) return 0.0F;
        if (t >= 1.0F) return 1.0F;
        return switch (this) {
            case LINEAR -> t;
            case EASE_IN_SINE -> 1.0F - (float) Math.cos(t * Math.PI / 2.0);
            case EASE_OUT_SINE -> (float) Math.sin(t * Math.PI / 2.0);
            case EASE_IN_OUT_SINE -> -((float) Math.cos(Math.PI * t) - 1.0F) / 2.0F;
            case EASE_IN_QUAD -> t * t;
            case EASE_OUT_QUAD -> 1.0F - (1.0F - t) * (1.0F - t);
            case EASE_IN_OUT_QUAD -> t < 0.5F ? 2.0F * t * t : 1.0F - (float) Math.pow(-2.0F * t + 2.0F, 2) / 2.0F;
            case EASE_IN_CUBIC -> t * t * t;
            case EASE_OUT_CUBIC -> Easing.outCubic(t);
            case EASE_IN_OUT_CUBIC -> t < 0.5F ? 4.0F * t * t * t : 1.0F - (float) Math.pow(-2.0F * t + 2.0F, 3) / 2.0F;
            case EASE_IN_BACK -> Easing.inBack(t, BACK_OVERSHOOT);
            case EASE_OUT_BACK -> Easing.outBack(t, BACK_OVERSHOOT);
            case EASE_IN_OUT_BACK -> Easing.inOutBack(t, BACK_OVERSHOOT);
            case EASE_OUT_ELASTIC -> {
                float c4 = (float) (2.0 * Math.PI / 3.0);
                yield (float) Math.pow(2.0, -10.0 * t) * (float) Math.sin((t * 10.0 - 0.75) * c4) + 1.0F;
            }
        };
    }
}
