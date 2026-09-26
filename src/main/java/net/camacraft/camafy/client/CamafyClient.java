package net.camacraft.camafy.client;

import net.camacraft.camafy.client.camera.CameraShake;
import net.camacraft.camafy.client.gui.hud.XpBarSlot;
import net.camacraft.camafy.client.sound.AudioEffects;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * Wires up Camafy's client-side helpers. Only called on a physical client.
 *
 * <p>Each helper registers its own listeners here, explicitly, rather than through
 * {@code @EventBusSubscriber}, so everything Camafy does on its own is visible in one place:
 * <ul>
 *   <li>{@link XpBarSlot}: draws the winning XP-bar claim and cancels vanilla's XP and jump bars
 *       while one is showing (nothing happens until a mod claims the slot);</li>
 *   <li>{@link AudioEffects}: applies requested low-pass muffling to game audio (nothing is touched
 *       until a mod requests it);</li>
 *   <li>{@link CameraShake}: ticks and applies shakes registered with it.</li>
 * </ul>
 * The rest of the client toolkit ({@code HudBar}, {@code HudOverlays}, {@code Keys}, ...) is plain
 * library code that runs only when a mod calls it.
 */
public final class CamafyClient {
    private CamafyClient() {}

    /** Called once from Camafy's mod constructor. */
    public static void init(FMLJavaModLoadingContext context) {
        IEventBus forgeBus = MinecraftForge.EVENT_BUS;
        IEventBus modBus = context.getModEventBus();
        XpBarSlot.bootstrap(forgeBus);
        AudioEffects.bootstrap(forgeBus, modBus);
        CameraShake.bootstrap(forgeBus);
    }
}
