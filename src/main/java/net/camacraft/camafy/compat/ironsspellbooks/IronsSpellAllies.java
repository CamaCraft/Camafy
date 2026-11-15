package net.camacraft.camafy.compat.ironsspellbooks;

import net.camacraft.camafy.minigame.MatchPolicies;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Iron's Spells 'n Spellbooks' idea of allies, made to follow the match hosts' sides ({@code MatchPolicies.allied}).
 *
 * <p>Iron's decides whom a harmful spell spares ({@code DamageSources.isFriendlyFireBetween}: a spell's damage, its
 * roots, freezes, slows and fields, and a summon's restraint) and whom a heal reaches ({@code Utils.shouldHealEntity}:
 * healing circles, clouds of regeneration, fortify, haste, cleanse) by the game's scoreboard teams. A minigame's teams
 * are no scoreboard teams on the server (Game Start shows them to clients as teams of their own only), so in a match
 * every spell hurt team mates and every heal reached the enemy. While a host has a say about both bodies, these two
 * questions are answered from it instead ({@code IronsSpellAlliesMixin}, {@code IronsHealAlliesMixin}):
 * <ul>
 *   <li>a harmful spell spares a body on the caster's side unless the host lets them hurt each other (a match with
 *       friendly fire on: {@code MatchPolicies.canHarm}); a body on another side is not spared (the host's own damage
 *       rules still hold where the damage lands);</li>
 *   <li>a heal reaches exactly the bodies on the healer's side.</li>
 * </ul>
 * Where no host has a say (outside matches), Iron's answers as it always did. Applied only with Iron's 1.20.1-3.x
 * (the version these were written against; {@code CamafyMixinPlugin}); {@code -Dcamafy.ironsSpellsAllies=false}
 * leaves Iron's own answers everywhere.
 *
 * @since 0.1.95
 */
public final class IronsSpellAllies {

    private static final boolean ON = !"false".equals(System.getProperty("camafy.ironsSpellsAllies"));

    private IronsSpellAllies() {}

    /** Whether the switch lets the answers here count. */
    public static boolean on() {
        return ON;
    }

    /**
     * Iron's friendly-fire question: true when a harmful spell of {@code attacker} must spare {@code target}; null when
     * no host has a say about them (Iron's own answer counts then).
     */
    @Nullable
    public static Boolean spares(@Nullable Entity attacker, @Nullable Entity target) {
        if (!ON || attacker == null || target == null || attacker == target) return null;
        Boolean allied = MatchPolicies.allied(attacker, target);
        if (allied == null) return null;
        if (!allied) return false;
        return !MatchPolicies.canHarm(attacker, target);
    }

    /** Iron's heal question: whether a heal of {@code healer} reaches {@code target}; null when no host has a say. */
    @Nullable
    public static Boolean heals(@Nullable Entity healer, @Nullable Entity target) {
        if (!ON || healer == null || target == null || healer == target) return null;
        return MatchPolicies.allied(healer, target);
    }
}
