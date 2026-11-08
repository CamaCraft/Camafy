package net.camacraft.camafy.client.sound;

import com.mojang.blaze3d.audio.Channel;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.CamafyClientConfig;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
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

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Live effects on what the game is playing: an OpenAL EFX low-pass filter, the muffled
 * "underwater / about to black out" sound Full Stop uses for drowning and g-force, and the
 * distance muffling More Weathers puts on far thunder.
 *
 * <p>One arbiter for every mod. A request is either on <em>all</em> sound ({@link #setLowPass},
 * kept under its owner's id) or on <em>one</em> playing sound ({@link #setChannelLowPass}, under
 * its owner's id and the sound's channel). What a source gets is the product of every request
 * that applies to it: a mod's muffle of everything and another's muffle of one sound both apply,
 * and one mod lifting its request never un-muffles another's. A request stays until its owner
 * changes or clears it; all of them are dropped on disconnect.
 *
 * <p>How it is applied, and why:
 * <ul>
 *   <li>OpenAL copies a filter's settings into a source when the filter is attached, so a source's
 *       gains are changed by attaching the (one) filter object again with new settings. Every
 *       write to a source is a step in what it plays, so a source is written only when what it
 *       should get has changed, and gains move toward their target by at most {@link #SLEW} an
 *       engine tick (a muffle lifting takes about a third of a second), except that a sound just
 *       starting takes its value at once.</li>
 *   <li>A source is written on the sound thread, in {@code SoundEngine}'s own tick and right after
 *       the engine has looked at that source (see {@code SoundEngineTickMixin}), and the moment a
 *       source starts ({@code PlaySoundSourceEvent} / {@code PlayStreamingSourceEvent}, after every
 *       other listener, so a per-sound request made by one of them is in the first sample). A
 *       muffled source is written again every engine tick even when nothing changed: VS Genesis
 *       0.7.3 resets every playing source's direct filter every tick in that same loop (to no
 *       filter outside its space), and anything written at another time was undone for part of
 *       each tick, heard as clicks and bursts of unmuffled sound.</li>
 *   <li>Where another mod muffles everything itself ({@code camafy-client.toml},
 *       {@code audio.foreignMuffledDimensions}: VS Genesis's Great Unknown), the arbiter stands
 *       down and writes nothing, so the two don't take turns on the same sources.</li>
 *   <li>The low-pass sits on a source's direct path only: what the source sends to the auxiliary
 *       effect slots (Sound Physics' reverb) goes round it, and the echoes of sounds were heard through
 *       a full blackout. While a request on all sound is in force, every slot in the context has its
 *       gain scaled by the requests' gain times their treble gain, eased as the sources are, and gets
 *       its own gain back when the muffle lifts ({@code audio.muffleReverb}, 0.1.81). A request on one
 *       sound leaves the slots alone.</li>
 *   <li>Every OpenAL call runs on the sound engine's own thread: the game's AL error checks run
 *       there, and AL calls from the game thread raced them and filled the log with errors from
 *       Mojang's own code.</li>
 *   <li>A sound-engine reload (F3+T, a resource pack change, a new output device) destroys the AL
 *       context and the filter with it; a new one is made on the next request.</li>
 *   <li>If EFX isn't available, or the sound engine's internals can't be reached, all of this is a
 *       silent no-op (logged once).</li>
 * </ul>
 * Reaches the sound engine's channels by reflection (see {@code SoundAccess}); the one mixin is the
 * engine-tick hook.
 */
public final class AudioEffects {
    /** Gains at or above this count as "no filter". */
    private static final float TRANSPARENT = 0.999F;
    /** The most a source's gain moves in one engine tick. */
    private static final float SLEW = 0.15F;
    /** A change smaller than this isn't worth a write. */
    private static final float EPSILON = 0.002F;

    /** Requests on all sound, by owner: {gain, gainHf}. */
    private static final Map<ResourceLocation, float[]> GLOBAL = new ConcurrentHashMap<>();
    /** Every source with a request of its own, or with Camafy's filter attached (identity keys: Channel has no equals). */
    private static final Map<Channel, Source> SOURCES = new ConcurrentHashMap<>();
    /** The engine's live channels as of the last client tick. */
    private static volatile Set<Channel> live = Collections.emptySet();

    private static final class Source {
        /** Requests on this sound only, by owner. */
        final Map<ResourceLocation, float[]> requests = new ConcurrentHashMap<>();
        // The rest is the sound thread's.
        /** The gains the source is being eased to; NaN before its first write. */
        float gain = Float.NaN, gainHf = Float.NaN;
        boolean attached;
        float writtenGain = 1.0F, writtenHf = 1.0F;
    }

    private static boolean bootstrapped;

    /** The filter object in the current AL context, or -1. Written on the sound thread. */
    private static volatile int filter = -1;
    /** EFX turned out to be unavailable in the current AL context. */
    private static volatile boolean efxMissing;
    /** Whether a request on all sound is in force (and not stood down). Written on the game thread. */
    private static volatile boolean filtering;
    /** Another mod's muffle owns the dimension the player is in. Written on the game thread. */
    private static volatile boolean standDown;

    // ---- the reverb path (0.1.81) --------------------------------------------------------------

    /** Auxiliary effect slot ids are probed from 1 up to this. */
    private static final int MAX_SLOT = 64;
    private static final boolean REVERB_FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.muffleReverb"));
    /** The slots whose gain Camafy holds down, by id: {the gain it had, the gain Camafy wrote}. Sound thread. */
    private static final Map<Integer, float[]> SLOTS = new ConcurrentHashMap<>();
    private static volatile boolean slotsHeld;
    /** The factor the slots' gains are eased to. Sound thread. */
    private static volatile float slotFactor = 1.0F;
    /** How often a held slot's gain was found written by someone else (another mod setting it under Camafy). */
    private static volatile int slotOverwrites;

    private AudioEffects() {}

    // ---- requests -------------------------------------------------------------------------------

    /**
     * Requests a low-pass on all game sound. Both gains run from 0 to 1: {@code gain} scales the
     * whole signal, {@code gainHf} the high frequencies on top of that; 1 and 1 is no effect.
     * Call as often as you like (every tick while it changes); the latest value per owner counts.
     */
    public static void setLowPass(ResourceLocation owner, float gain, float gainHf) {
        Objects.requireNonNull(owner, "owner");
        GLOBAL.put(owner, new float[]{clamp01(gain), clamp01(gainHf)});
    }

    /**
     * Full Stop's muffle curve: {@code cutoff} 1 is open, 0 is fully muffled; gain is
     * {@code 0.05 + 0.95 * cutoff} and the high-frequency gain {@code cutoff^3}, so the treble goes
     * well before the volume does.
     */
    public static void setLowPassCutoff(ResourceLocation owner, float cutoff) {
        float c = clamp01(cutoff);
        setLowPass(owner, 0.05F + (c * 0.95F), c * c * c);
    }

    /** Withdraws this owner's request on all sound. */
    public static void clear(ResourceLocation owner) {
        GLOBAL.remove(owner);
    }

    /**
     * Requests a low-pass on one playing sound, by its channel (from a {@code PlaySoundSourceEvent}
     * / {@code PlayStreamingSourceEvent} listener, where the channel is handed out: made there, at
     * any priority above {@code LOWEST}, it is in the sound's first sample). Gains as for
     * {@link #setLowPass}; the sound also gets every request on all sound. Call again as the value
     * changes (each client tick, say); the request goes when the sound ends, or when
     * {@link #clearChannel cleared}.
     *
     * @since 0.1.15
     */
    public static void setChannelLowPass(Channel channel, ResourceLocation owner, float gain, float gainHf) {
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(owner, "owner");
        SOURCES.computeIfAbsent(channel, c -> new Source()).requests.put(owner, new float[]{clamp01(gain), clamp01(gainHf)});
    }

    /** @since 0.1.15 */
    public static void clearChannel(Channel channel, ResourceLocation owner) {
        Source src = SOURCES.get(channel);
        if (src != null) src.requests.remove(owner);
    }

    /**
     * Whether the engine was still playing this channel at the last client tick (false as well for a
     * channel that has only just started: check after a tick or two).
     *
     * @since 0.1.15
     */
    public static boolean isLive(Channel channel) {
        return live.contains(channel);
    }

    /** Whether a request on all sound is muffling it now. */
    public static boolean isFiltering() {
        return filtering;
    }

    /**
     * Whether Camafy's effects are standing down because another mod muffles everything in this
     * dimension itself ({@code audio.foreignMuffledDimensions}).
     *
     * @since 0.1.15
     */
    public static boolean isStandingDown() {
        return standDown;
    }

    /** False once it is known that effects can't work here (no EFX, or unreachable internals). */
    public static boolean isAvailable() {
        return SoundAccess.available() && !efxMissing;
    }

    // ---- wiring ---------------------------------------------------------------------------------

    /** Called once from {@code CamafyClient.init}. */
    @ApiStatus.Internal
    public static synchronized void bootstrap(IEventBus forgeBus, IEventBus modBus) {
        if (bootstrapped) return;
        bootstrapped = true;
        forgeBus.addListener(EventPriority.NORMAL, false, TickEvent.ClientTickEvent.class, AudioEffects::onClientTick);
        // last, so a per-sound request another listener makes for this sound is already there
        forgeBus.addListener(EventPriority.LOWEST, false, PlaySoundSourceEvent.class, AudioEffects::onSourceStarted);
        forgeBus.addListener(EventPriority.LOWEST, false, PlayStreamingSourceEvent.class, AudioEffects::onSourceStarted);
        forgeBus.addListener(EventPriority.NORMAL, false, ClientPlayerNetworkEvent.LoggingOut.class, e -> {
            GLOBAL.clear();
            for (Source src : SOURCES.values()) src.requests.clear();
        });
        modBus.addListener(EventPriority.NORMAL, false, SoundEngineLoadEvent.class, AudioEffects::onEngineLoad);
    }

    /** Game thread, each tick: the flags, and the live-channel snapshot that prunes ended sounds. */
    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !SoundAccess.available()) return;
        float gain = 1.0F, gainHf = 1.0F;
        for (float[] request : GLOBAL.values()) {
            gain *= request[0];
            gainHf *= request[1];
        }
        ClientLevel level = Minecraft.getInstance().level;
        standDown = level != null && CamafyClientConfig.foreignMuffledDimension(level.dimension().location());
        filtering = !standDown && (gain < TRANSPARENT || gainHf < TRANSPARENT);
        // the reverb path goes down with a muffle of everything: the slots' gains scaled by gain x treble gain (0.1.81)
        float reverb = filtering && !REVERB_FORCED_OFF && CamafyClientConfig.muffleReverb() ? gain * gainHf : 1.0F;
        boolean slots = reverb < TRANSPARENT || slotsHeld;

        if (SOURCES.isEmpty() && !slots) {
            live = Collections.emptySet();
            return;
        }
        ChannelAccess access = SoundAccess.channelAccess();
        if (access == null) return;
        access.executeOnChannels(channels -> {
            Set<Channel> set = Collections.newSetFromMap(new IdentityHashMap<>());
            channels.forEach(set::add);
            live = set;
            SOURCES.keySet().removeIf(channel -> !set.contains(channel));
            if (slots) applySlots(reverb);
        });
    }

    /**
     * Game thread, from the engine's tick for each playing sound, after the engine and everything
     * injected there (Genesis's filter reset) has had its turn: our gains again, on the sound thread.
     */
    @ApiStatus.Internal
    public static void onEngineTick(ChannelAccess.ChannelHandle handle) {
        if (GLOBAL.isEmpty() && SOURCES.isEmpty()) return;
        handle.execute(channel -> apply(channel, true));
    }

    /** Sound thread, right after a new source starts playing. */
    private static void onSourceStarted(SoundEvent.SoundSourceEvent event) {
        if (GLOBAL.isEmpty() && SOURCES.isEmpty()) return;
        apply(event.getChannel(), true);
    }

    /** The AL context died with the old engine; the filter id and every source mean nothing in the new one. */
    private static void onEngineLoad(SoundEngineLoadEvent event) {
        filter = -1;
        efxMissing = false;
        SOURCES.clear();
        SLOTS.clear();
        slotsHeld = false;
        slotFactor = 1.0F;
        live = Collections.emptySet();
    }

    /**
     * Sound thread, once a client tick while a muffle of everything is in force or slots are still held: every
     * auxiliary effect slot in the context (Sound Physics' reverb) has its gain scaled by {@code target}, eased by
     * {@link #SLEW} a tick, from the gain it had; a slot someone else wrote meanwhile takes that as its new base; at 1
     * every slot gets its own gain back and is let go.
     */
    private static void applySlots(float target) {
        if (efxMissing) return;
        slotFactor += clamp(target - slotFactor, -SLEW, SLEW);
        boolean on = slotFactor < TRANSPARENT;
        if (!on && SLOTS.isEmpty()) {
            slotsHeld = false;
            return;
        }
        try {
            if (ensureFilter() == -1) return;
            AL10.alGetError();
            for (int id = 1; id <= MAX_SLOT; id++) {
                float[] slot = SLOTS.get(id);
                if (!EXTEfx.alIsAuxiliaryEffectSlot(id)) {
                    if (slot != null) SLOTS.remove(id);
                    continue;
                }
                float current = EXTEfx.alGetAuxiliaryEffectSlotf(id, EXTEfx.AL_EFFECTSLOT_GAIN);
                if (slot == null) {
                    if (!on) continue;
                    slot = new float[]{current, Float.NaN};
                    SLOTS.put(id, slot);
                } else if (!Float.isNaN(slot[1]) && Math.abs(current - slot[1]) > EPSILON) {
                    slot[0] = current;
                    slotOverwrites++;
                }
                float want = on ? slot[0] * slotFactor : slot[0];
                if (Float.isNaN(slot[1]) || Math.abs(want - current) > EPSILON) {
                    EXTEfx.alAuxiliaryEffectSlotf(id, EXTEfx.AL_EFFECTSLOT_GAIN, want);
                    slot[1] = want;
                }
                if (!on) SLOTS.remove(id);
            }
        } catch (RuntimeException | LinkageError e) {
            giveUp("failed to scale the reverb slots", e);
        } finally {
            AL10.alGetError();
        }
        slotsHeld = !SLOTS.isEmpty();
    }

    /**
     * For the pack harness: what the sound thread sees of the muffle. Keys: {@code filtering}, {@code standDown},
     * {@code efxMissing}, {@code slotFactor}, {@code slotOverwrites}, {@code playing}, {@code attached} (sources
     * carrying Camafy's filter) and {@code slots} (by id: {@code gain}, and Camafy's {@code base} and {@code written}
     * for a held slot, else -1).
     *
     * @since 0.1.81
     */
    @ApiStatus.Internal
    public static CompletableFuture<Map<String, Object>> debugState() {
        CompletableFuture<Map<String, Object>> future = new CompletableFuture<>();
        ChannelAccess access = SoundAccess.channelAccess();
        if (access == null) {
            future.complete(Map.of("available", false));
            return future;
        }
        access.executeOnChannels(channels -> {
            Map<String, Object> state = new LinkedHashMap<>();
            try {
                state.put("available", true);
                state.put("filtering", filtering);
                state.put("standDown", standDown);
                state.put("efxMissing", efxMissing);
                state.put("slotFactor", slotFactor);
                state.put("slotOverwrites", slotOverwrites);
                int[] counts = new int[2];
                channels.forEach(channel -> {
                    counts[0]++;
                    Source src = SOURCES.get(channel);
                    if (src != null && src.attached) counts[1]++;
                });
                state.put("playing", counts[0]);
                state.put("attached", counts[1]);
                Map<String, Object> slots = new LinkedHashMap<>();
                if (!efxMissing && ensureFilter() != -1) {
                    for (int id = 1; id <= MAX_SLOT; id++) {
                        if (!EXTEfx.alIsAuxiliaryEffectSlot(id)) continue;
                        float[] held = SLOTS.get(id);
                        Map<String, Object> slot = new LinkedHashMap<>();
                        slot.put("gain", EXTEfx.alGetAuxiliaryEffectSlotf(id, EXTEfx.AL_EFFECTSLOT_GAIN));
                        slot.put("base", held == null ? -1.0F : held[0]);
                        slot.put("written", held == null || Float.isNaN(held[1]) ? -1.0F : held[1]);
                        slots.put(String.valueOf(id), slot);
                    }
                    AL10.alGetError();
                }
                state.put("slots", slots);
            } catch (RuntimeException | LinkageError e) {
                state.put("error", e.toString());
            }
            future.complete(state);
        });
        return future;
    }

    // ---- the sound thread -----------------------------------------------------------------------

    /**
     * What this source should get now, written if it differs from what it has (or always, with
     * {@code force}: something else may have overwritten it since).
     */
    private static void apply(Channel channel, boolean force) {
        Source src = SOURCES.get(channel);
        float gain = 1.0F, gainHf = 1.0F;
        if (!standDown) {
            for (float[] request : GLOBAL.values()) {
                gain *= request[0];
                gainHf *= request[1];
            }
            if (src != null) {
                for (float[] request : src.requests.values()) {
                    gain *= request[0];
                    gainHf *= request[1];
                }
            }
        }
        boolean wanted = gain < TRANSPARENT || gainHf < TRANSPARENT;
        if (src == null) {
            if (!wanted) return; // nothing asked of it and nothing on it: not ours
            src = SOURCES.computeIfAbsent(channel, c -> new Source());
        }
        if (Float.isNaN(src.gain) || standDown) {
            src.gain = gain;
            src.gainHf = gainHf;
        } else {
            src.gain += clamp(gain - src.gain, -SLEW, SLEW);
            src.gainHf += clamp(gainHf - src.gainHf, -SLEW, SLEW);
        }
        boolean on = src.gain < TRANSPARENT || src.gainHf < TRANSPARENT;
        try {
            if (!on) {
                if (src.attached) {
                    attach(channel, EXTEfx.AL_FILTER_NULL);
                    src.attached = false;
                    src.writtenGain = src.writtenHf = 1.0F;
                }
                if (!wanted && src.requests.isEmpty()) SOURCES.remove(channel, src);
                return;
            }
            if (!force && src.attached
                    && Math.abs(src.gain - src.writtenGain) < EPSILON && Math.abs(src.gainHf - src.writtenHf) < EPSILON) {
                return;
            }
            int id = ensureFilter();
            if (id == -1) return;
            EXTEfx.alFilterf(id, EXTEfx.AL_LOWPASS_GAIN, src.gain);
            EXTEfx.alFilterf(id, EXTEfx.AL_LOWPASS_GAINHF, src.gainHf);
            attach(channel, id);
            src.attached = true;
            src.writtenGain = src.gain;
            src.writtenHf = src.gainHf;
        } catch (RuntimeException | LinkageError e) {
            giveUp("failed to apply the low-pass filter", e);
        } finally {
            // Drain anything our calls raised so the game's next check doesn't blame itself.
            AL10.alGetError();
        }
    }

    private static void attach(Channel channel, int filterId) {
        int source = SoundAccess.source(channel);
        if (source != 0) AL10.alSourcei(source, EXTEfx.AL_DIRECT_FILTER, filterId);
    }

    /** The filter for the current context, created on first use; -1 if impossible. */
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

    private static float clamp(float v, float min, float max) {
        return v < min ? min : Math.min(v, max);
    }
}
