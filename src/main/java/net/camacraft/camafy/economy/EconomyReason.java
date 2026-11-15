package net.camacraft.camafy.economy;

/**
 * Why money moves: every change of a balance carries one, so the economy mod can log and audit it. {@code mod} is
 * the mod that asked (its mod id), {@code key} what kind of change it is ({@code <modid>:<what>}, for example
 * {@code gamestart:match_reward} or {@code gamestart:unlock}) and {@code detail} a line for a person reading the log
 * (the game, the perk, the staff member). None is ever null.
 *
 * @since 0.1.96
 */
public record EconomyReason(String mod, String key, String detail) {

    public EconomyReason {
        mod = mod == null ? "" : mod.trim();
        key = key == null ? "" : key.trim();
        detail = detail == null ? "" : detail.replace('\n', ' ').replace('\r', ' ');
    }

    public static EconomyReason of(String mod, String key, String detail) {
        return new EconomyReason(mod, key, detail);
    }

    /** Whether it names a mod and a key (a change without them is refused). */
    public boolean valid() {
        return !mod.isEmpty() && !key.isEmpty();
    }

    @Override
    public String toString() {
        return key + " (" + mod + ")" + (detail.isEmpty() ? "" : ": " + detail);
    }
}
