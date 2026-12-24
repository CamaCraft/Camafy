package net.camacraft.camafy.client.weather;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;

/**
 * Patch {@code flash_under_clouds} (0.1.168): lightning lights the world for those under the clouds, not over them.
 *
 * <p>The game answers a strike by lifting the whole light map to full daylight for a tick or two, wherever the player is.
 * On the ground in the storm that is right. High over the clouds at night it lit every chunk and every one of Distant
 * Horizons' LODs, kilometres of land far from the storm, because its LODs take the same light map; the storm below, whose
 * flash it was, looked no different from the rest. With the camera above the cloud layer the flash is not there: the bolts,
 * and the glow in the clouds round them (More Weathers' distant lightning), are what is seen from up there. Hook:
 * {@code ClientLevel.getSkyFlashTime}'s answer, which the light map, the sky's colour and the colour of coloured bolts all
 * read. Worlds without clouds are left alone.
 */
public final class FlashUnderClouds {
    /** The thickness of the cloud layer over its base. */
    private static final double LAYER = 4.0;
    private static long hidden;

    private FlashUnderClouds() {
    }

    /** The sky flash as this camera sees it. */
    public static int seen(ClientLevel level, int flash) {
        if (flash <= 0) return flash;
        float base = level.effects().getCloudHeight();
        if (Float.isNaN(base)) return flash;
        Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        if (!camera.isInitialized() || camera.getPosition().y <= base + LAYER) return flash;
        hidden++;
        return 0;
    }

    /** For the harness: how often a flash was answered with none. */
    public static long hidden() {
        return hidden;
    }
}
