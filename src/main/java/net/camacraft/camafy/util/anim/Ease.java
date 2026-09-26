package net.camacraft.camafy.util.anim;

/**
 * Named easing curves over {@code t} in [0, 1] (clamped). The set Binders exposes in its
 * config, so its enum can map straight onto this one. The arithmetic (including where it
 * rounds to float) is Binders' own, so its animations are bit-identical after the move.
 */
public enum Ease {
    LINEAR,
    EASE_IN_SINE, EASE_OUT_SINE, EASE_IN_OUT_SINE,
    EASE_IN_QUAD, EASE_OUT_QUAD, EASE_IN_OUT_QUAD,
    EASE_IN_CUBIC, EASE_OUT_CUBIC, EASE_IN_OUT_CUBIC,
    EASE_IN_BACK, EASE_OUT_BACK, EASE_IN_OUT_BACK,
    EASE_OUT_ELASTIC;

    private static final float C1 = 1.70158F;
    private static final float C2 = C1 * 1.525F;
    private static final float C3 = C1 + 1;
    private static final float C4 = (2 * (float) Math.PI) / 3;

    public float apply(float t) {
        if (t <= 0) return 0;
        if (t >= 1) return 1;
        return switch (this) {
            case LINEAR -> t;
            case EASE_IN_SINE -> 1 - (float) Math.cos((t * Math.PI) / 2);
            case EASE_OUT_SINE -> (float) Math.sin((t * Math.PI) / 2);
            case EASE_IN_OUT_SINE -> -(float) (Math.cos(Math.PI * t) - 1) / 2;
            case EASE_IN_QUAD -> t * t;
            case EASE_OUT_QUAD -> 1 - (1 - t) * (1 - t);
            case EASE_IN_OUT_QUAD -> t < 0.5 ? 2 * t * t : 1 - (float) Math.pow(-2 * t + 2, 2) / 2;
            case EASE_IN_CUBIC -> t * t * t;
            case EASE_OUT_CUBIC -> 1 - (float) Math.pow(1 - t, 3);
            case EASE_IN_OUT_CUBIC -> t < 0.5 ? 4 * t * t * t : 1 - (float) Math.pow(-2 * t + 2, 3) / 2;
            case EASE_IN_BACK -> C3 * t * t * t - C1 * t * t;
            case EASE_OUT_BACK -> 1 + C3 * (float) Math.pow(t - 1, 3) + C1 * (float) Math.pow(t - 1, 2);
            case EASE_IN_OUT_BACK -> t < 0.5
                    ? ((float) Math.pow(2 * t, 2) * ((C2 + 1) * 2 * t - C2)) / 2
                    : ((float) Math.pow(2 * t - 2, 2) * ((C2 + 1) * (t * 2 - 2) + C2) + 2) / 2;
            case EASE_OUT_ELASTIC -> (float) Math.pow(2, -10 * t) * (float) Math.sin((t * 10 - 0.75) * C4) + 1;
        };
    }
}
