package net.camacraft.camafy.compat.genesis;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.compat.ModPresence;
import net.minecraft.core.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.level.SleepFinishedTimeEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * The time of day on a VS Genesis planet other than the overworld ({@code genesis.localTimeOnPlanets}): {@code /time set}
 * run there sets that planet's time, and sleeping through its night brings its morning.
 *
 * <p><b>Why:</b> Genesis 0.7 has one clock for every planet (the game time plus an offset that {@code /time} moves) and
 * works out each planet's time of day from where that planet stands on its orbit and how far it has turned. Its
 * {@code setDayTime} only moves the clock for the overworld, so {@code /time set} sets the clock itself: Earth's hour
 * (near enough, by Genesis' choice of Earth's orbit), and on any other planet whatever hour that clock is there. The owner's
 * {@code /time set midnight} on a Multiworld planet (2026-10-23) gave dawn there: clock 18000 is 23994 on that planet
 * (Earth: 16958). And a planet other than the overworld never moved the clock when its players slept, so they woke
 * to the same night.
 *
 * <p><b>How:</b> after {@code /time set} has run ({@code mixin.genesis.TimeCommandLocalTimeMixin}) and when a night is
 * slept through in such a world ({@link SleepFinishedTimeEvent}), the clock is moved to the value nearest the one Genesis
 * set (for sleeping: the first one after now) at which the planet's sun stands where that time of day puts it, found from
 * Genesis' own maths for its sky ({@code VantagePoint}, the planet's turn and the star's place, the same angle its
 * {@code Level.getDayTime} reads) by Newton's method on the sun's angle, to the whole tick. The clock moves through the
 * overworld's {@code setDayTime}, Genesis' own way: it tells every client, and the overworld's vanilla day time goes with
 * it (Genesis keeps the two together: each overworld tick it sets its clock to that day time plus one, so a clock moved
 * without it was put back the tick after). Every planet's hour moves with the clock (they share one), and Earth keeps
 * Genesis' behaviour. A body whose
 * sun never turns round its sky (none in Genesis' data) is left to Genesis. Only with Genesis 0.7.x;
 * {@code -Dcamafy.genesisLocalTime=false} forces it off for a run. Since 0.1.47.
 *
 * <p>Since 0.1.152 (patch {@link #SLEEP_PATCH}) a night slept through in the overworld ends at the overworld's own
 * sunrise too: the answer to the sleep event, which vanilla then sets as the day time and Genesis takes as its clock.</p>
 */
public final class GenesisLocalTime {
    private static final double TAU = Math.PI * 2D;
    /** How far apart (ticks) the two looks that give the sun's speed across the sky are. */
    private static final int PROBE = 200;
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.genesisLocalTime"));

    private static volatile boolean looked;
    private static volatile boolean broken;
    private static MethodHandle getTicks;
    private static MethodHandle vantagePoint;
    private static MethodHandle celestial;
    private static MethodHandle registry;
    private static MethodHandle rotation;
    private static MethodHandle nearestStar;
    private static MethodHandle position;
    private static Class<?> onCelestial;

    private GenesisLocalTime() {}

    public static void init(IEventBus forge) {
        if (!ModPresence.version("genesis").startsWith("1.20.1-0.7.")) return;
        forge.addListener(GenesisLocalTime::sleptThrough);
    }

    /** Whether {@code /time set} and sleeping in this level go by its own time of day: a planet other than the overworld. */
    public static boolean applies(ServerLevel level) {
        if (FORCED_OFF || !CamafyConfig.genesisLocalTimeOnPlanets() || level.dimension().equals(Level.OVERWORLD)) return false;
        return handles() && sun(level, clock(level)) != null;
    }

    /** After {@code /time set <timeOfDay>} run in {@code level}: that time of day there, if the level is such a planet. */
    public static void timeSet(ServerLevel level, long timeOfDay) {
        if (!applies(level)) return;
        Solution found = solve(level, clock(level), angleOf(timeOfDay));
        if (found == null) {
            Camafy.LOGGER.info("[Camafy] /time set in {}: Genesis' clock kept (no clock gives its sun that place)", level.dimension().location());
            return;
        }
        moveClockTo(level.getServer(), found.clock);
    }

    /**
     * Patch {@code genesis_sleep_morning} (0.1.152): a night slept through in the overworld under Genesis wakes everyone at
     * the overworld's own sunrise. Vanilla wakes at the next whole 24000 of the day time, which is Genesis' clock; Genesis
     * works Earth's hour out from its orbit and turn, and that hour drifts from the clock's 24000s, unevenly (the hour at
     * a whole day of the clock: 23890 on day 1, 16023 on day 123, 15656 on day 124): on the live server a night slept
     * through ended at hour 12125, with night coming again. Other planets go the same way, by this patch or by {@code genesis.localTimeOnPlanets} (0.1.47).
     * {@code -Dcamafy.genesisSleepMorning=false} turns it off for a run.
     */
    public static final String SLEEP_PATCH = "genesis_sleep_morning";

    private static final class SleepOn {
        static final boolean ON = net.camacraft.camafy.patch.Patches.isOn(SLEEP_PATCH)
                && !"false".equalsIgnoreCase(System.getProperty("camafy.genesisSleepMorning"));
    }

    /** The last night slept through: the level, the clock before and after, its hour then, and vanilla's wake (the tests). */
    private static volatile String lastWake = "";

    public static String lastWake() {
        return lastWake;
    }

    /** A night slept through on a planet: its next morning. */
    private static void sleptThrough(SleepFinishedTimeEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        boolean overworld = level.dimension().equals(Level.OVERWORLD);
        if (overworld ? !SleepOn.ON : !(SleepOn.ON || applies(level))) return;
        if (!handles()) return;
        long now = clock(level);
        if (sun(level, now) == null) return; // not on a planet: vanilla's wake
        Solution found = nextMorning(level, now);
        if (found == null) return;
        long vanilla = event.getNewTime();
        if (overworld) {
            // vanilla sets the day time to the event's answer right after, and Genesis moves its clock with it
            if (!event.setTimeAddition(found.clock)) return;
        } else {
            moveClockTo(level.getServer(), found.clock);
        }
        long hour = timeOfDayAt(level, found.clock);
        long vanillaHour = overworld ? timeOfDayAt(level, vanilla) : -1L;
        lastWake = level.dimension().location() + " clock " + now + " -> " + found.clock + " hour " + hour + " vanilla " + vanilla + " (hour " + vanillaHour + ")";
        Camafy.LOGGER.info("[Camafy] a night slept through in {}: its sunrise at Genesis' clock {} (hour {}){}", level.dimension().location(),
                found.clock, hour, overworld ? "; the next whole day of the clock, " + vanilla + ", would have been hour " + vanillaHour : "");
    }

    /**
     * The first clock after {@code now} at which the level's sun has just risen, or null when Genesis' sky can't say. The
     * sun is kept over the horizon at the clock found (Newton's method stops within half a tick of it, and a sun a hair
     * under it would let the sleepers lie down again at once).
     */
    private static @Nullable Solution nextMorning(Level level, long now) {
        double morning = angleOf(0L);
        Solution found = solve(level, now, morning);
        // the first morning after now: a day further on while the nearest one is behind
        for (int i = 0; found != null && found.clock <= now && i < 3; i++) {
            found = solve(level, found.clock + Math.max(1L, Math.round(TAU / Math.abs(found.slope))), morning);
        }
        if (found == null || found.clock <= now) return null;
        long clock = found.clock;
        for (int i = 0; i < 40; i++) {
            Vector3d toStar = sun(level, clock);
            if (toStar == null || toStar.y >= 0D) break;
            clock++;
        }
        return new Solution(clock, found.slope);
    }

    /** Genesis' clock for the level (the game time plus its offset). */
    public static long clock(Level level) {
        if (!handles()) return level.getGameTime();
        try {
            return (long) getTicks.invokeExact(level);
        } catch (Throwable t) {
            fail(t);
            return level.getGameTime();
        }
    }

    /**
     * The time of day Genesis gives the level at {@code clock} ({@code Level.getDayTime} as Genesis answers it then), or -1
     * when the level isn't on a planet. For the harness.
     */
    public static long timeOfDayAt(Level level, long clock) {
        Vector3d toStar = handles() ? sun(level, clock) : null;
        if (toStar == null) return -1L;
        double fromEast = (1D - toStar.x) / 4D;
        return (long) ((toStar.y < 0D ? 1D - fromEast : fromEast) * 24000D);
    }

    /** Moves Genesis' clock to {@code clock} the way {@code /time} does: through the overworld, whose day time goes with it. */
    private static void moveClockTo(MinecraftServer server, long clock) {
        server.overworld().setDayTime(clock);
    }

    private record Solution(long clock, double slope) {}

    /** The clock nearest {@code start} at which the level's sun stands at {@code target} (radians from east, up positive). */
    private static @Nullable Solution solve(Level level, long start, double target) {
        long clock = start;
        for (int i = 0; i < 32; i++) {
            Vector3d here = sun(level, clock);
            Vector3d ahead = sun(level, clock + PROBE);
            if (here == null || ahead == null) return null;
            double angle = Math.atan2(here.y, here.x);
            double slope = wrap(Math.atan2(ahead.y, ahead.x) - angle) / PROBE;
            if (!(Math.abs(slope) > 1.0E-9D)) return null;
            // the clock moves in whole ticks: within half a tick of the place is there
            long step = Math.round(wrap(target - angle) / slope);
            if (step == 0L) return new Solution(clock, slope);
            clock += step;
        }
        return null;
    }

    /** The sun's angle above east (radians, up positive) at which Genesis reads {@code timeOfDay}: its formula turned round. */
    static double angleOf(long timeOfDay) {
        double day = Math.floorMod(timeOfDay, 24000L) / 24000D;
        double east = day <= 0.5D ? 1D - 4D * day : 1D - 4D * (1D - day);
        double up = Math.sqrt(Math.max(0D, 1D - east * east));
        return Math.atan2(day <= 0.5D ? up : -up, east);
    }

    private static double wrap(double angle) {
        angle %= TAU;
        if (angle > Math.PI) angle -= TAU;
        if (angle <= -Math.PI) angle += TAU;
        return angle;
    }

    /**
     * The direction to the nearest star in the sky of the level's planet at {@code clock} ({@code x} east, {@code y} up),
     * as Genesis works it out for its {@code Level.getDayTime}; null off a planet.
     */
    private static @Nullable Vector3d sun(Level level, long clock) {
        try {
            Object vantage = vantagePoint.invoke(level, (Vector3dc) new Vector3d(), clock, 0F);
            if (!onCelestial.isInstance(vantage)) return null;
            Object body = celestial.invoke(vantage);
            Registry<?> bodies = (Registry<?>) registry.invoke(vantage);
            Object star = nearestStar.invoke(body, clock, 0F, bodies);
            Vector3dc starAt = (Vector3dc) position.invoke(star, clock, 0F, bodies);
            Vector3dc bodyAt = (Vector3dc) position.invoke(body, clock, 0F, bodies);
            Vector3d toStar = new Vector3d(starAt).sub(bodyAt).normalize();
            toStar.rotate(new Quaterniond((Quaterniondc) rotation.invoke(vantage)).conjugate());
            return toStar;
        } catch (Throwable t) {
            fail(t);
            return null;
        }
    }

    private static boolean handles() {
        if (!looked) {
            synchronized (GenesisLocalTime.class) {
                if (!looked) {
                    try {
                        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                        Class<?> genesis = Class.forName("shipwrights.genesis.GenesisMod");
                        Class<?> vantage = Class.forName("shipwrights.genesis.space.VantagePoint");
                        Class<?> body = Class.forName("shipwrights.genesis.space.Celestial");
                        onCelestial = Class.forName("shipwrights.genesis.space.VantagePoint$OnCelestial");
                        getTicks = lookup.findStatic(genesis, "getTicks", MethodType.methodType(long.class, Level.class));
                        vantagePoint = lookup.findStatic(vantage, "get",
                                MethodType.methodType(vantage, Level.class, Vector3dc.class, long.class, float.class));
                        celestial = lookup.findVirtual(onCelestial, "celestial", MethodType.methodType(body));
                        registry = lookup.findVirtual(onCelestial, "registry", MethodType.methodType(Registry.class));
                        rotation = lookup.findVirtual(onCelestial, "getRotation", MethodType.methodType(Quaterniondc.class));
                        nearestStar = lookup.findVirtual(body, "getNearestStar", MethodType.methodType(body, long.class, float.class, Registry.class));
                        position = lookup.findVirtual(body, "getPosition", MethodType.methodType(Vector3dc.class, long.class, float.class, Registry.class));
                    } catch (ReflectiveOperationException | LinkageError e) {
                        broken = true;
                        Camafy.LOGGER.warn("[Camafy] VS Genesis' sky maths aren't where Camafy looks ({}); its planets keep Genesis' clock",
                                e.toString());
                    }
                    looked = true;
                }
            }
        }
        return !broken;
    }

    private static void fail(Throwable t) {
        if (broken) return;
        broken = true;
        Camafy.LOGGER.warn("[Camafy] reading VS Genesis' sky failed; its planets keep Genesis' clock (genesis.localTimeOnPlanets)", t);
    }
}
