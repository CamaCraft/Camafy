package net.camacraft.camafy.combat.blame;

import net.minecraft.network.chat.Component;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DeathMessageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A hazard's damage with the player who made the hazard as its cause ({@link KillCredit}): the same damage type
 * (so every tag, protection, immunity and difficulty scaling of the original applies unchanged), the same direct
 * entity and position (a falling anvil is still the anvil, so a shield blocks what it blocked), and the culprit as
 * {@link #getEntity()}, which is how the game and other mods read a kill: the kill credit, the player kill stats,
 * advancements, Game Start's kill events.
 *
 * <p>Its death message is the hazard's own ("... by lava placed by ..."): a translation key with the English text as
 * its fallback, so a client without Camafy shows the English line, and a pack's own wording when the config gives one.
 * A falling or bad-respawn-point type normally builds its message elsewhere (the combat tracker's fall messages,
 * "Intentional Game Design"); {@link #type()} answers with a copy whose death message type is the default, so the
 * tracker asks this source.
 */
public final class BlamedDamageSource extends DamageSource {
    private static final Map<DamageType, DamageType> DEFAULT_MESSAGE = new ConcurrentHashMap<>();
    private final Entity culprit;
    private final String kind;
    private final String message;

    BlamedDamageSource(DamageSource original, Entity culprit, String kind, String message) {
        super(original.typeHolder(), original.getDirectEntity(), culprit, original.sourcePositionRaw());
        this.culprit = culprit;
        this.kind = kind;
        this.message = message;
    }

    /** The player (or the body standing in for one) the hazard is blamed on. */
    public Entity culprit() {
        return culprit;
    }

    /** The hazard's kind as the config names it ({@code lava}, {@code falling}, {@code undermined}, ...). */
    public String kind() {
        return kind;
    }

    /** Which death message this is ({@code lava}, {@code falling_anvil}, {@code undermined_void}, ...). */
    public String message() {
        return message;
    }

    @Override
    public DamageType type() {
        DamageType type = super.type();
        if (type.deathMessageType() == DeathMessageType.DEFAULT) return type;
        return DEFAULT_MESSAGE.computeIfAbsent(type, t ->
                new DamageType(t.msgId(), t.scaling(), t.exhaustion(), t.effects(), DeathMessageType.DEFAULT));
    }

    @Override
    public Component getLocalizedDeathMessage(LivingEntity victim) {
        return KillCredit.deathMessage(message, KillCredit.nameOf(victim), KillCredit.nameOf(culprit));
    }

    @Override
    public String toString() {
        return "BlamedDamageSource (" + getMsgId() + " by " + culprit.getName().getString() + ", " + message + ")";
    }
}
