package net.camacraft.camafy.tick;

import net.camacraft.camafy.compat.vs.impl.VsTickRate;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * Where a world's tick rate manager is (1.20.3's {@code Level.tickRateManager()} / {@code MinecraftServer.tickRateManager()}):
 * the server's on the server object (every server level answers with it), a client level's on the level. Both are
 * put there by mixins ({@link Holder}). Also the pieces of 1.20.3's server loop that 1.20.1's {@code runServer}
 * takes from here each iteration.
 *
 * @since 0.1.57
 */
public final class TickRates {
    /** Carried by {@code MinecraftServer} (a {@link ServerTickRateManager}) and by {@code ClientLevel}, through mixins. */
    public interface Holder {
        TickRateManager camafy$tickRateManager();
    }

    /** The integrated server says whether the game is paused (1.20.3's {@code MinecraftServer.isPaused}). */
    public interface Pausable {
        boolean camafy$isPaused();
    }

    /** A level that is neither a server level nor a client level (a mod's stand-in): runs normally at 20 a second. */
    private static final TickRateManager UNMANAGED = new TickRateManager();

    /** Set on the server thread while a frozen {@code ServerLevel.tick} runs: its border, raids, dragon fight and scheduled ticks stand down. */
    private static final ThreadLocal<boolean[]> FROZEN_LEVEL_TICK = ThreadLocal.withInitial(() -> new boolean[1]);
    /** Set while a frozen {@code ServerChunkCache.tick(haveTime, true)} runs: no chunk is ticked, no ticket ages. */
    private static final ThreadLocal<boolean[]> FROZEN_CHUNK_TICK = ThreadLocal.withInitial(() -> new boolean[1]);

    private TickRates() {
    }

    public static ServerTickRateManager of(MinecraftServer server) {
        return (ServerTickRateManager) ((Holder) server).camafy$tickRateManager();
    }

    public static TickRateManager of(Level level) {
        if (level instanceof ServerLevel serverLevel) return of(serverLevel.getServer());
        if (level instanceof Holder holder) return holder.camafy$tickRateManager();
        return UNMANAGED;
    }

    public static boolean isPaused(MinecraftServer server) {
        return server instanceof Pausable pausable && pausable.camafy$isPaused();
    }

    public static void enterLevelTick(boolean frozen) {
        FROZEN_LEVEL_TICK.get()[0] = frozen;
    }

    public static void exitLevelTick() {
        FROZEN_LEVEL_TICK.get()[0] = false;
    }

    /** Whether this thread is inside a server level's tick with the game not running normally. */
    public static boolean inFrozenLevelTick() {
        return FROZEN_LEVEL_TICK.get()[0];
    }

    public static void enterChunkTick(boolean frozen) {
        FROZEN_CHUNK_TICK.get()[0] = frozen;
    }

    public static void exitChunkTick() {
        FROZEN_CHUNK_TICK.get()[0] = false;
    }

    /** Whether this thread is inside a server chunk source's tick with the game not running normally. */
    public static boolean inFrozenChunkTick() {
        return FROZEN_CHUNK_TICK.get()[0];
    }

    /**
     * 1.20.3's loop head, run by {@code runServer} before it reads the clock each iteration: the sprint check and this
     * tick's length, then Valkyrien Skies told whether the command holds the clockwork (anything but 20 a second,
     * running, not sprinting) and whether this tick's game elements run. True for a sprint tick: the loop then sets
     * its next tick time to now (no catching up on a sprint).
     */
    public static boolean beginLoopIteration(MinecraftServer server, ServerTickRateManager manager) {
        boolean sprintTick = manager.beginLoopIteration(isPaused(server));
        boolean wanted = manager.isFrozen() || manager.frozenTicksToRun() > 0 || manager.isSprinting() || manager.tickrate() != 20.0F;
        boolean runs = !manager.isFrozen() || manager.frozenTicksToRun() > 0;
        VsTickRate.beginTick(wanted, runs);
        return sprintTick;
    }

    /**
     * 1.20.3's autosave interval: 300 seconds of ticks at the rate (at the measured rate while sprinting), at least
     * 100 ticks. 1.20.1 saves when {@code tickCount} divides 6000; that constant becomes this.
     */
    public static int autosaveInterval(MinecraftServer server, ServerTickRateManager manager) {
        float ticksPerSecond;
        if (manager.isSprinting()) {
            long averageTickNanos = (long) (server.getAverageTickTime() * (float) TickRateManager.NANOSECONDS_PER_MILLISECOND) + 1L;
            ticksPerSecond = (float) TickRateManager.NANOSECONDS_PER_SECOND / (float) averageTickNanos;
        } else {
            ticksPerSecond = manager.tickrate();
        }
        return Math.max(100, (int) (ticksPerSecond * 300.0F));
    }

    /** Players learn the state when they join, respawn or change worlds, as 1.20.3's {@code PlayerList.sendLevelInfo} tells them. */
    public static void init(IEventBus forge) {
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> joined(e.getEntity()));
        forge.addListener((PlayerEvent.PlayerRespawnEvent e) -> joined(e.getEntity()));
        forge.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> joined(e.getEntity()));
    }

    private static void joined(Player player) {
        if (player instanceof ServerPlayer serverPlayer && serverPlayer.getServer() != null) {
            of(serverPlayer.getServer()).updateJoiningPlayer(serverPlayer);
        }
    }
}
