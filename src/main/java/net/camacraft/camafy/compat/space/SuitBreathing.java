package net.camacraft.camafy.compat.space;

import net.camacraft.camafy.patch.Patches;
import net.minecraftforge.event.entity.living.LivingBreatheEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * Patch {@code space_suit_air} (0.1.158): a body in a whole space suit that gives air ({@link SpaceSuits#suppliesAir})
 * does not drown. Forge's breathe event (fired from the game's own breathing, on both sides, so the air bubbles on a
 * player's screen stay full as the server's do) is answered "can breathe, and the air refills": under water, in
 * honey or any liquid a body drowns in, the suit's air keeps the bar full and fills it again after thin air took
 * some. The suit draws on its tank as it does wherever it is breathed from ({@link SpaceSuits#breathe}; Ad Astra draws
 * under water itself). Answered late, so a mod that judged the body breathing already is left as it is.
 */
public final class SuitBreathing {
    public static final String PATCH = "space_suit_air";

    private SuitBreathing() {
    }

    public static void init(IEventBus forge) {
        forge.addListener(EventPriority.LOW, SuitBreathing::onBreathe);
    }

    private static void onBreathe(LivingBreatheEvent event) {
        if (event.canBreathe()) return;
        if (!Patches.isOn(PATCH)) return;
        var body = event.getEntity();
        if (!SpaceSuits.suppliesAir(body)) return;
        event.setCanBreathe(true);
        event.setCanRefillAir(true);
        SpaceSuits.breathe(body);
    }
}
