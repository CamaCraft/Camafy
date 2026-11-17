package net.camacraft.camafy.combat.blame;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.eventbus.api.Event;

/**
 * Posted on Forge's bus after a living thing died of a hazard {@link KillCredit} blamed on a player (or a body standing
 * in for one): the death event has already gone out, with the culprit as its attacker. Not cancelable.
 */
public class BlamedKillEvent extends Event {
    private final LivingEntity victim;
    private final Entity culprit;
    private final BlamedDamageSource source;

    public BlamedKillEvent(LivingEntity victim, Entity culprit, BlamedDamageSource source) {
        this.victim = victim;
        this.culprit = culprit;
        this.source = source;
    }

    public LivingEntity getVictim() {
        return victim;
    }

    /** Who made the hazard. */
    public Entity getCulprit() {
        return culprit;
    }

    /** The hazard's kind ({@code lava}, {@code falling}, {@code undermined}, a pack's own). */
    public String getKind() {
        return source.kind();
    }

    /** Which death message it was ({@code falling_anvil}, {@code undermined_void}, ...). */
    public String getMessage() {
        return source.message();
    }

    public BlamedDamageSource getSource() {
        return source;
    }
}
