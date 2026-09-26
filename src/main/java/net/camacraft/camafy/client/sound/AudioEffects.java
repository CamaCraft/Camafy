package net.camacraft.camafy.client.sound;

import com.mojang.blaze3d.audio.Channel;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.sound.PlaySoundSourceEvent;
import net.minecraftforge.client.event.sound.PlayStreamingSourceEvent;
import net.minecraftforge.client.event.sound.SoundEngineLoadEvent;
import net.minecraftforge.client.event.sound.SoundEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.ApiStatus;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.EXTEfx;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Live effects on everything the game is playing: an OpenAL EFX low-pass filter, the muffled
 * "underwater / about to black out" sound Full Stop uses for drowning and g-force.
 *
 * <p>Several mods can ask at once. Each request is kept under its owner's id and the strongest
 * wins (lowest gain, lowest high-frequency gain), so one mod lifting its muffle can't un-muffle
 * another's. A request stays until its owner changes or {@link #clear clears} it; all requests
 * are dropped on disconnect.
 *
 * <p>How it is applied, and why:
 * <ul>
 *   <li>OpenAL copies a filter's settings into a source when the filter is attached, so changing
 *       the filter later changes nothing already playing. While any request is active the filter
 *       is therefore re-attached to every live source each client tick, and to each new source the
 *       moment it starts ({@code PlaySoundSourceEvent} / {@code PlayStreamingSourceEvent}).</li>
 *   <li>Once nothing is requested, sources are set back to no filter for a few ticks (catching
 *       ones that were starting) and then left alone, so this costs nothing when unused.</li>
 *   <li>Every OpenAL call runs on the sound engine's own thread (through
 *       {@code ChannelAccess.executeOnChannels}): the game's AL error checks run there, and AL calls
 *       from the game thread raced them and filled the log with errors from Mojang's own code.</li>
 *   <li>A sound-engine reload (F3+T, a resource pack change, a new output device) destroys the AL
 *       context and the filter with it; a new one is made on the next request.</li>
 *   <li>If EFX isn't available, or the sound engine's internals can't be reached, all of this is a
 *       silent no-op (logged once).</li>
 * </ul>
 * Reaches the sound engine by reflection (see {@code SoundAccess}), not mixins.
 */
public final class AudioEffects {
    /** Gains at or above this count as "no filter". */
    private static final float TRANSPARENT = 0.999F;
    /** Ticks sources keep being reset after the last request goes, for ones that were mid-start. */
    private static final int RESET_TICKS = 3;

    private static final Map<ResourceLocation, float[]> REQUESTS = new ConcurrentHashMap<>();

    // Game thread only.
    private static boolean touchedSources;
    private static int idleTicks;
    private static boolean bootstrapped;

    /** The filter object in the current AL context, or -1. Written on the sound thread. */
    private static volatile int filter = -1;
    /** EFX turned out to be unavailable in the current AL context. */
    private static volatile boolean efxMissing;
    /** Whether sources starting now should get the filter. Written on the game thread. */
    private static volatile boolean filtering;

    private AudioEffects() {}

    /**
     * Requests a low-pass on all game sound. Both gains run from 0 to 1: {@code gain} scales the
     * whole signal, {@code gainHf} the high frequencies on top of that; 1 and 1 is no effect.
     * Call as often as you like (every tick while it changes); the latest value per owner counts.
     */
    public static void setLowPass(ResourceLocation owner, float gain, float gainHf) {
        Objects.requireNonNull(owner, "owner");
        REQUESTS.put(owner, new float[]{clamp01(gain), clamp01(gainHf)});
    }

    /**
     * Full Stop's muffle curve: {@code cutoff} 1 is open, 0 is fully muffled; gain is
     * {@code 0.05 + 0.95 * cutoff} and the high-frequency gain {@code cutoff³}, so the treble goes
     * well before the volume does.
     */
    public static void setLowPassCutoff(ResourceLocation owner, float cutoff) {
        float c = clamp01(cutoff);
        setLowPass(owner, 0.05F + (c * 0.95F), c * c * c);
    }

    /** Withdraws this owner's request. */
    public static void clear(ResourceLocation owner) {
        REQUESTS.remove(owner);
    }

    /** Whether any request is currently muffling sound. */
    public static boolean isFiltering() {
        return filtering;
    }

    /** False once it is known that effects can't work here (no EFX, or unreachable internals). */
    public static boolean isAvailable() {
        return SoundAccess.available() && !efxMissing;
    }

    /** Called once from {@code CamafyClient.init}. */
    @ApiStatus.Internal
    public static synchronized void bootstrap(IEventBus forgeBus, IEventBus modBus) {
        if (bootstrapped) return;
        bootstrapped = true;
        forgeBus.addListener(EventPriority.NORMAL, false, TickEvent.ClientTickEvent.class, AudioEffects::onClientTick);
        forgeBus.addListener(EventPriority.NORMAL, false, PlaySoundSourceEvent.class, AudioEffects::onSourceStarted);
        forgeBus.addListener(EventPriority.NORMAL, false, PlayStreamingSourceEvent.class, AudioEffects::onSourceStarted);
        forgeBus.addListener(EventPriority.NORMAL, false, ClientPlayerNetworkEvent.LoggingOut.class, e -> REQUESTS.clear());
        modBus.addListener(EventPriority.NORMAL, false, SoundEngineLoadEvent.class, AudioEffects::onEngineLoad);
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !SoundAccess.available()) return;

        float gain = 1.0F, gainHf = 1.0F;
        for (float[] request : REQUESTS.values()) {
            gain = Math.min(gain, request[0]);
            gainHf = Math.min(gainHf, request[1]);
        }
        boolean wanted = gain < TRANSPARENT || gainHf < TRANSPARENT;

        if (wanted && !efxMissing) {
            ChannelAccess access = SoundAccess.channelAccess();
            if (access == null) return;
            filtering = true;
            touchedSources = true;
            idleTicks = 0;
            float g = gain, hf = gainHf;
            access.executeOnChannels(channels -> {
                try {
                    int id = ensureFilter();
                    if (id == -1) return;
                    EXTEfx.alFilterf(id, EXTEfx.AL_LOWPASS_GAIN, g);
                    EXTEfx.alFilterf(id, EXTEfx.AL_LOWPASS_GAINHF, hf);
                    channels.forEach(channel -> attach(channel, id));
                } catch (RuntimeException | LinkageError e) {
                    giveUp("failed to apply the low-pass filter", e);
                } finally {
                    // Drain anything our calls raised so the game's next check doesn't blame itself.
                    AL10.alGetError();
                }
            });
        } else if (touchedSources) {
            filtering = false;
            ChannelAccess access = SoundAccess.channelAccess();
            if (access != null) {
                access.executeOnChannels(channels -> {
                    try {
                        channels.forEach(channel -> attach(channel, EXTEfx.AL_FILTER_NULL));
                    } catch (RuntimeException | LinkageError ignored) {
                        // Nothing was filtering if this can't run either.
                    } finally {
                        AL10.alGetError();
                    }
                });
            }
            if (++idleTicks >= RESET_TICKS) touchedSources = false;
        }
    }

    /** Fired on the sound thread, right after a new source starts playing. */
    private static void onSourceStarted(SoundEvent.SoundSourceEvent event) {
        int id = filter;
        if (!filtering || id == -1) return;
        try {
            attach(event.getChannel(), id);
        } catch (RuntimeException | LinkageError ignored) {
            // A source that fails to take the filter just plays unfiltered until next tick.
        } finally {
            AL10.alGetError();
        }
    }

    /** The AL context died with the old engine; the filter id means nothing in the new one. */
    private static void onEngineLoad(SoundEngineLoadEvent event) {
        filter = -1;
        efxMissing = false;
        touchedSources = false;
    }

    private static void attach(Channel channel, int filterId) {
        int source = SoundAccess.source(channel);
        if (source != 0) AL10.alSourcei(source, EXTEfx.AL_DIRECT_FILTER, filterId);
    }

    /** On the sound thread: the filter for the current context, created on first use; -1 if impossible. */
    private static int ensureFilter() {
        int id = filter;
        if (id != -1 || efxMissing) return id;
        long context = ALC10.alcGetCurrentContext();
        if (context == 0L) return -1; // sound engine not running (yet); try again next tick
        long device = ALC10.alcGetContextsDevice(context);
        if (!ALC10.alcIsExtensionPresent(device, "ALC_EXT_EFX")) {
            efxMissing = true;
            LogOnce.warn(Camafy.LOGGER, "camafy:audio_effects/no_efx",
                    "OpenAL EFX is not available; Camafy audio effects (muffling) are disabled");
            return -1;
        }
        AL10.alGetError();
        id = EXTEfx.alGenFilters();
        EXTEfx.alFilteri(id, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_LOWPASS);
        int error = AL10.alGetError();
        if (error != AL10.AL_NO_ERROR) {
            efxMissing = true;
            LogOnce.warn(Camafy.LOGGER, "camafy:audio_effects/no_filter",
                    "Could not create an OpenAL low-pass filter (AL error {}); Camafy audio effects are disabled", error);
            return -1;
        }
        filter = id;
        return id;
    }

    private static void giveUp(String what, Throwable t) {
        efxMissing = true;
        LogOnce.error(Camafy.LOGGER, "camafy:audio_effects/failed", "Camafy audio effects {}; disabled until the sound engine reloads", what, t);
    }

    /** Into [0, 1]; NaN (a 0/0 upstream) means no effect rather than an AL error. */
    private static float clamp01(float v) {
        if (Float.isNaN(v)) return 1.0F;
        return v < 0.0F ? 0.0F : Math.min(v, 1.0F);
    }
}
