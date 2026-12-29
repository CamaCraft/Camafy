package net.camacraft.camafy.client.camera;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.ApiStatus;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.DoubleSupplier;

/**
 * Trauma-model camera shake, Space Events' impact rumble made reusable. Events add
 * <em>trauma</em> (0 to 1); it drains by a fixed amount each tick; the shake is trauma squared,
 * so a hard hit rattles and a light one barely registers, and it fades out with a tail rather
 * than stopping dead. The motion is two sines per axis at unrelated frequencies with phases
 * re-rolled on every hit, so no two impacts shake alike and none look like a regular wobble.
 *
 * <p>Use an instance directly ({@link #tick()} each client tick, {@link #apply} in
 * {@code ViewportEvent.ComputeCameraAngles}), or {@link #register} one and Camafy does both,
 * and clears it on disconnect.
 *
 * <p>Not for shakes driven by a mod's own clock rather than by hits: a charge held too long
 * trembles in the hand ({@code client.charge.HandTremor}), and Nice Catch's rod strain while a
 * fish runs is a plain function of its fight timer and stays in the mod.
 */
public final class CameraShake {
    private static final Map<ResourceLocation, Registered> REGISTERED = new ConcurrentHashMap<>();
    private static boolean bootstrapped;

    private final Profile profile;
    private float trauma;
    private int ticks;
    private float seedA = 1.3F, seedB = 7.1F, seedC = 3.7F;

    /**
     * How a shake feels.
     *
     * @param decayPerTick trauma drained each tick
     * @param timeScale    how fast the motion runs (ticks are multiplied by this)
     * @param yawDegrees   peak yaw at full trauma and strength 1 (the sines peak a little below this)
     * @param pitchDegrees peak pitch, likewise
     * @param rollDegrees  peak roll, likewise
     */
    public record Profile(float decayPerTick, float timeScale, float yawDegrees, float pitchDegrees, float rollDegrees) {
        /** Space Events' meteor-impact rumble: about 45 ticks from full to still. */
        public static final Profile IMPACT = new Profile(0.022F, 0.9F, 2.4F, 1.8F, 1.1F);
    }

    public CameraShake(Profile profile) {
        this.profile = Objects.requireNonNull(profile, "profile");
    }

    /** Adds trauma (the total is capped at 1) and re-rolls the motion's phases. */
    public void addTrauma(float amount) {
        trauma = Mth.clamp(trauma + amount, 0.0F, 1.0F);
        seedA = (float) (Math.random() * 10);
        seedB = (float) (Math.random() * 10);
        seedC = (float) (Math.random() * 10);
    }

    /** Once per client tick. */
    public void tick() {
        ticks++;
        if (trauma > 0.0F) trauma = Math.max(0.0F, trauma - profile.decayPerTick);
    }

    public void reset() {
        trauma = 0.0F;
    }

    public float trauma() {
        return trauma;
    }

    /** Adds this frame's shake to the camera angles, scaled by {@code strength} (a player's setting). */
    public void apply(ViewportEvent.ComputeCameraAngles event, float strength) {
        if (trauma <= 0.0F || strength <= 0.0F) return;
        float shake = trauma * trauma * strength;
        float t = (ticks + (float) event.getPartialTick()) * profile.timeScale;
        float yaw = (Mth.sin(t * 2.3F + seedA) * 0.6F + Mth.sin(t * 5.1F + seedB) * 0.4F) * shake * profile.yawDegrees;
        float pitch = (Mth.sin(t * 2.9F + seedB) * 0.6F + Mth.sin(t * 6.3F + seedC) * 0.4F) * shake * profile.pitchDegrees;
        float roll = (Mth.sin(t * 1.7F + seedC) * 0.7F + Mth.sin(t * 4.4F + seedA) * 0.3F) * shake * profile.rollDegrees;
        event.setYaw(event.getYaw() + yaw);
        event.setPitch(event.getPitch() + pitch);
        event.setRoll(event.getRoll() + roll);
    }

    /**
     * A shake Camafy runs for you: ticked at the end of every client tick (paused or not, in a
     * world or not), applied to the camera every frame at {@code strength}, and reset on
     * disconnect. Registering an id again replaces the old shake.
     */
    public static CameraShake register(ResourceLocation id, Profile profile, DoubleSupplier strength) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(strength, "strength");
        CameraShake shake = new CameraShake(profile);
        REGISTERED.put(id, new Registered(shake, strength));
        return shake;
    }

    public static void unregister(ResourceLocation id) {
        REGISTERED.remove(id);
    }

    /** Called once from {@code CamafyClient.init}. */
    @ApiStatus.Internal
    public static synchronized void bootstrap(IEventBus forgeBus) {
        if (bootstrapped) return;
        bootstrapped = true;
        forgeBus.addListener(EventPriority.NORMAL, false, TickEvent.ClientTickEvent.class, e -> {
            if (e.phase == TickEvent.Phase.END) REGISTERED.values().forEach(r -> r.shake.tick());
        });
        // Camera-angle rule across the mods built on Camafy: handlers that set angles outright (a kart camera)
        // run at HIGH or above; handlers that add to them (shakes, bounces) run at NORMAL or below.
        // Shakes are purely additive, so they go last (LOW) and survive any absolute writer.
        forgeBus.addListener(EventPriority.LOW, false, ViewportEvent.ComputeCameraAngles.class, e -> {
            for (Registered r : REGISTERED.values()) {
                // Only read the strength (usually a config value) while there is something to shake.
                if (r.shake.trauma > 0.0F) r.shake.apply(e, (float) r.strength.getAsDouble());
            }
        });
        forgeBus.addListener(EventPriority.NORMAL, false, ClientPlayerNetworkEvent.LoggingOut.class,
                e -> REGISTERED.values().forEach(r -> r.shake.reset()));
    }

    private record Registered(CameraShake shake, DoubleSupplier strength) {}
}
