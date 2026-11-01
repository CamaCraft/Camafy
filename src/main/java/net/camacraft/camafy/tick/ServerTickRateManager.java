package net.camacraft.camafy.tick;

import net.camacraft.camafy.command.TickCommand;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * 1.20.3's {@code net.minecraft.server.ServerTickRateManager}, ported as it is, plus the three numbers 1.20.1's
 * millisecond server loop needs from it each iteration ({@link #beginLoopIteration}). The state packets go over
 * {@code camafy:tick} ({@link TickNet}); the sprint report is sent as vanilla sends it, as the server's own command
 * feedback.
 *
 * @since 0.1.57
 */
public class ServerTickRateManager extends TickRateManager {
    private long remainingSprintTicks = 0L;
    private long sprintTickStartTime = 0L;
    private long sprintTimeSpend = 0L;
    private long scheduledCurrentSprintTicks = 0L;
    private boolean previousIsFrozen = false;
    private final MinecraftServer server;

    /** 1.20.1's loop counts milliseconds: this iteration's tick length, whether it is a sprint tick, the nanoseconds owed. */
    private long loopTickMillis = 50L;
    private boolean loopSprintTick;
    private long owedNanos;

    public ServerTickRateManager(MinecraftServer server) {
        this.server = server;
    }

    public MinecraftServer server() {
        return server;
    }

    public boolean isSprinting() {
        return scheduledCurrentSprintTicks > 0L;
    }

    @Override
    public void setFrozen(boolean frozen) {
        super.setFrozen(frozen);
        updateStateToClients();
    }

    private void updateStateToClients() {
        TickNet.broadcastState(server, this);
    }

    private void updateStepTicks() {
        TickNet.broadcastStep(server, this);
    }

    public boolean stepGameIfPaused(int ticks) {
        if (!isFrozen()) return false;
        frozenTicksToRun = ticks;
        updateStepTicks();
        return true;
    }

    public boolean stopStepping() {
        if (frozenTicksToRun > 0) {
            frozenTicksToRun = 0;
            updateStepTicks();
            return true;
        }
        return false;
    }

    public boolean stopSprinting() {
        if (remainingSprintTicks > 0L) {
            finishTickSprint();
            return true;
        }
        return false;
    }

    /** Starts a sprint of {@code ticks}; true when one was already running (the command reports it interrupted). */
    public boolean requestGameToSprint(int ticks) {
        boolean wasSprinting = remainingSprintTicks > 0L;
        sprintTimeSpend = 0L;
        scheduledCurrentSprintTicks = ticks;
        remainingSprintTicks = ticks;
        previousIsFrozen = isFrozen();
        setFrozen(false);
        return wasSprinting;
    }

    private void finishTickSprint() {
        long ticksRun = scheduledCurrentSprintTicks - remainingSprintTicks;
        double millisSpent = Math.max(1.0D, (double) sprintTimeSpend) / (double) NANOSECONDS_PER_MILLISECOND;
        int ticksPerSecond = (int) ((double) (MILLISECONDS_PER_SECOND * ticksRun) / millisSpent);
        String millisPerTick = String.format("%.2f", ticksRun == 0L ? (double) millisecondsPerTick() : millisSpent / (double) ticksRun);
        scheduledCurrentSprintTicks = 0L;
        sprintTimeSpend = 0L;
        server.createCommandSourceStack().sendSuccess(() -> TickCommand.message("commands.tick.sprint.report", ticksPerSecond, millisPerTick), true);
        remainingSprintTicks = 0L;
        setFrozen(previousIsFrozen);
        onTickRateChanged();
    }

    /** The loop head asks whether this tick is run without waiting; false ends a finished sprint. */
    public boolean checkShouldSprintThisTick() {
        if (!runGameElements) return false;
        if (remainingSprintTicks > 0L) {
            sprintTickStartTime = System.nanoTime();
            --remainingSprintTicks;
            return true;
        }
        finishTickSprint();
        return false;
    }

    public void endTickWork() {
        sprintTimeSpend += System.nanoTime() - sprintTickStartTime;
    }

    @Override
    public void setTickRate(float rate) {
        super.setTickRate(rate);
        onTickRateChanged();
        updateStateToClients();
    }

    /** A player who joined, respawned or changed worlds gets the state and the step count (1.20.3 sends both from {@code sendLevelInfo}). */
    public void updateJoiningPlayer(ServerPlayer player) {
        TickNet.sendState(player, this);
        TickNet.sendStep(player, this);
    }

    /**
     * 1.20.3's {@code MinecraftServer.onTickRateChanged} shortens the wait to the next autosave. 1.20.1 saves when its
     * tick count divides an interval, which {@link TickRates#autosaveInterval} already scales by the rate; nothing to do.
     */
    void onTickRateChanged() {
    }

    /** This loop iteration's tick length in whole milliseconds (0 for a sprint tick, or a rate above 1000 a second). */
    public long loopTickMillis() {
        return loopTickMillis;
    }

    /** Whether this loop iteration is a sprint tick: it runs without waiting and its time is charged to the sprint. */
    public boolean loopSprintTick() {
        return loopSprintTick;
    }

    /**
     * 1.20.3's first lines of every {@code runServer} iteration. A sprint tick (not paused, sprinting, and the sprint
     * has ticks left) runs without waiting; otherwise the tick is the rate's length, in whole milliseconds with the
     * rate's nanoseconds carried over, so 60 a second is 16, 17, 17, ... and the mean is exact. Returns whether this is
     * a sprint tick; the loop then sets its next tick time to now.
     */
    boolean beginLoopIteration(boolean paused) {
        if (!paused && isSprinting() && checkShouldSprintThisTick()) {
            loopTickMillis = 0L;
            loopSprintTick = true;
            owedNanos = 0L;
        } else {
            loopSprintTick = false;
            owedNanos += nanosecondsPerTick;
            long millis = owedNanos / NANOSECONDS_PER_MILLISECOND;
            owedNanos -= millis * NANOSECONDS_PER_MILLISECOND;
            loopTickMillis = millis;
        }
        return loopSprintTick;
    }
}
