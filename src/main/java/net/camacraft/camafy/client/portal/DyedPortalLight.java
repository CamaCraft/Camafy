package net.camacraft.camafy.client.portal;

import it.unimi.dsi.fastutil.longs.LongCollection;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Locale;

/**
 * The light of dyed nether portals (patch {@code dyed_portals}, 0.1.131): with Colorful Lighting 2.14.4 or newer, a dyed
 * portal block casts its dye's light instead of the purple {@code emitters.json} gives every portal. Camafy registers a
 * light colour override for {@link Blocks#NETHER_PORTAL} through Colorful Lighting's API
 * ({@code ColorfulLightingApi.registerBlockLightColorOverride}, by reflection: Camafy has no dependency on it) that
 * answers each dyed block's colour from {@link DyedPortalsClient}'s map and -1 for an undyed one (which keeps the purple),
 * and asks Colorful Lighting to spread the light again ({@code CLLightView.notifyBlockChanged}) for every block whose dye
 * arrives, changes or goes, the whole set sent at a log-in or a change of dimension included.
 *
 * <p><b>The colours:</b> each dye's colour ({@code DyeColor.getTextureDiffuseColors}) scaled until its brightest channel is
 * full, then taken 30% of the way toward white. Colorful Lighting's light level is its brightest channel, so every dye's
 * light is as bright as the purple's ({@code #d080ff}, whose blue is full); the 30% is the share that takes the purple dye
 * itself to that purple ({@code #d17dff}, the same colour in Colorful Lighting's four bits a channel), so a portal dyed
 * purple lights as an undyed one. The brightness is the block's own (11). The neutral dyes (white, light grey, grey,
 * black) light white to a cool white: a dye's light cannot be darker than the portal's without being dimmer.
 *
 * <p><b>Threads:</b> the override is called from Colorful Lighting's light worker and the chunk meshing threads; it reads
 * {@link DyedPortalsClient#dyeAt}, whose map is replaced and never changed in place, and a table made once. The relight
 * runs on the client thread, where the messages are handled, after the new map is in place.
 *
 * <p>Nothing happens without Colorful Lighting, with an older one (logged once) or with the patch off.
 */
public final class DyedPortalLight {
    private static final String API = "net.camacraft.colorfullighting.api.ColorfulLightingApi";
    private static final String PROVIDER = "net.camacraft.colorfullighting.api.CLBlockLightColorProvider";
    private static final String VIEW = "net.camacraft.colorfullighting.api.CLLightView";
    /** How far each dye's full-brightness colour goes toward white. */
    static final float WHITEN = 0.3F;
    private static final int[] LIGHT = new int[16];

    static {
        for (DyeColor dye : DyeColor.values()) LIGHT[dye.getId()] = lightOf(dye.getTextureDiffuseColors());
    }

    private static volatile String status = "not started";
    private static volatile boolean active;
    private static Method getLightView, notifyBlockChanged;
    private static volatile long relit;
    private static final java.util.concurrent.atomic.LongAdder ASKED = new java.util.concurrent.atomic.LongAdder();

    private DyedPortalLight() {}

    /** Called from {@link DyedPortalsClient#init} while the patch is on. */
    static void init(IEventBus mod) {
        mod.addListener((FMLClientSetupEvent e) -> register());
    }

    /** The light colour (0xRRGGBB) a portal dyed {@code dye} (0 to 15) casts. */
    public static int lightColour(int dye) {
        return LIGHT[dye];
    }

    /** A dye colour at full brightness, then {@link #WHITEN} toward white. Pure. */
    static int lightOf(float[] d) {
        float peak = Math.max(d[0], Math.max(d[1], d[2]));
        if (peak <= 0F) peak = 1F;
        int rgb = 0;
        for (int c = 0; c < 3; c++) {
            float v = Math.min(1F, d[c] / peak);
            v += (1F - v) * WHITEN;
            rgb = (rgb << 8) | Math.round(Math.max(0F, Math.min(1F, v)) * 255F);
        }
        return rgb;
    }

    private static synchronized void register() {
        if (active) return;
        if (!ModPresence.isLoaded("colorful_lighting")) {
            status = "no Colorful Lighting";
            return;
        }
        String version = ModPresence.version("colorful_lighting");
        try {
            Class<?> api = Class.forName(API);
            Class<?> provider = Class.forName(PROVIDER);
            Method register;
            try {
                register = api.getMethod("registerBlockLightColorOverride", Block.class, provider);
            } catch (NoSuchMethodException old) {
                status = "Colorful Lighting " + version + " has no light colour overrides (2.14.4 added them)";
                Camafy.LOGGER.info("[Camafy] dyed portals: {}; dyed portals keep its purple light", status);
                return;
            }
            getLightView = api.getMethod("getLightView", Level.class);
            notifyBlockChanged = Class.forName(VIEW).getMethod("notifyBlockChanged", BlockPos.class);
            InvocationHandler answer = (proxy, method, args) -> switch (method.getName()) {
                case "getLightColor" -> args != null && args.length == 3 && args[1] instanceof BlockPos pos ? colourAt(pos) : -1;
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> args != null && args.length == 1 && proxy == args[0];
                case "toString" -> "Camafy dyed portal light";
                default -> null;
            };
            Object override = Proxy.newProxyInstance(provider.getClassLoader(), new Class<?>[] {provider}, answer);
            register.invoke(null, Blocks.NETHER_PORTAL, override);
            active = true;
            status = "on (Colorful Lighting " + version + ")";
            Camafy.LOGGER.info("[Camafy] dyed portals: their light follows the dye (Colorful Lighting {})", version);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            status = "failed: " + e;
            Camafy.LOGGER.warn("[Camafy] dyed portals: Colorful Lighting's light colour override could not be registered; dyed portals keep its purple light", e);
        }
    }

    /** What the override answers for a portal block: its dye's light, or -1 (the configured purple). Any thread. */
    private static int colourAt(BlockPos pos) {
        ASKED.increment();
        int dye = DyedPortalsClient.dyeAt(pos);
        return dye < 0 || dye >= 16 ? -1 : LIGHT[dye];
    }

    /** Colorful Lighting spreads the light of these blocks again. Client thread, after the new dyes are in place. */
    static void relight(LongCollection positions) {
        if (!active || positions.isEmpty()) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        try {
            Object view = getLightView.invoke(null, level);
            if (view == null) return;
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (long p : positions) {
                // the engine keeps the position it is given (its request queues): an immutable one each
                notifyBlockChanged.invoke(view, at.set(p).immutable());
                relit++;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] dyed portals: Colorful Lighting could not be asked to relight the portal", e);
        }
    }

    /** For the harness and {@link DyedPortalsClient#snapshot}: whether the light follows the dye, and how often it was asked. */
    static String status() {
        return String.format(Locale.ROOT, "%s; %d blocks relit, %d answers", status, relit, ASKED.sum());
    }

    static boolean active() {
        return active;
    }
}
