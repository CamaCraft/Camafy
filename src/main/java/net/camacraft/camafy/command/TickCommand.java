package net.camacraft.camafy.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.tick.ServerTickRateManager;
import net.camacraft.camafy.tick.TickRates;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.TimeArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;

/**
 * 1.20.3's {@code /tick}, ported as it is: {@code query}, {@code rate <1-10000>}, {@code freeze}, {@code unfreeze},
 * {@code step [<time>|stop]}, {@code sprint <time>|stop}, permission level 3, vanilla's grammar, suggestions,
 * messages and return values. Every message is a translatable component with vanilla's key and the English text as
 * the fallback, so a client without Camafy's language file reads it too. Switch: {@code commands.tickCommand} in
 * camafy-common.toml ({@code -Dcamafy.tickCommand=false} for a run).
 *
 * @since 0.1.57
 */
public final class TickCommand {
    private static final float MAX_TICKRATE = 10000.0F;
    private static final String DEFAULT_TICKRATE = String.valueOf(20);

    /** Vanilla 1.20.3's en_us text for each key, the fallback for clients without Camafy's language file. */
    private static final Map<String, String> ENGLISH = Map.ofEntries(
            Map.entry("commands.tick.query.percentiles", "Percentiles: P50: %sms P95: %sms P99: %sms, sample: %s"),
            Map.entry("commands.tick.query.rate.running", "Target tick rate: %s per second.\nAverage time per tick: %sms (Target: %sms)"),
            Map.entry("commands.tick.query.rate.sprinting", "Target tick rate: %s per second (ignored, reference only).\nAverage time per tick: %sms"),
            Map.entry("commands.tick.rate.success", "Set the target tick rate to %s per second"),
            Map.entry("commands.tick.sprint.report", "Sprint completed with %s ticks per second, or %s ms per tick"),
            Map.entry("commands.tick.sprint.stop.fail", "No tick sprint in progress"),
            Map.entry("commands.tick.sprint.stop.success", "Interrupted the current tick sprint"),
            Map.entry("commands.tick.status.frozen", "The game is frozen"),
            Map.entry("commands.tick.status.lagging", "The game is running, but can't keep up with the target tick rate"),
            Map.entry("commands.tick.status.running", "The game is running normally"),
            Map.entry("commands.tick.status.sprinting", "The game is sprinting"),
            Map.entry("commands.tick.step.fail", "Unable to step the game - the game must be frozen first"),
            Map.entry("commands.tick.step.stop.fail", "No tick step in progress"),
            Map.entry("commands.tick.step.stop.success", "Interrupted the current tick step"),
            Map.entry("commands.tick.step.success", "Stepping %s tick(s)"));

    private TickCommand() {
    }

    public static void init(IEventBus forge) {
        CamafyCommands.add("tick", "1.20.3's tick command: query, rate <n>, freeze, unfreeze, step [<time>|stop], sprint <time>|stop");
        forge.addListener((RegisterCommandsEvent e) -> {
            if (CamafyConfig.tickCommand()) register(e.getDispatcher());
        });
    }

    /** A vanilla message by its key, the English text as the fallback. */
    public static MutableComponent message(String key, Object... args) {
        return Component.translatableWithFallback(key, ENGLISH.getOrDefault(key, key), args);
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("tick")
                .requires(net.camacraft.camafy.permission.Permissions.require("camafy", "command.tick", 3))
                .then(Commands.literal("query")
                        .executes(ctx -> tickQuery(ctx.getSource())))
                .then(Commands.literal("rate")
                        .then(Commands.argument("rate", FloatArgumentType.floatArg(1.0F, MAX_TICKRATE))
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(new String[]{DEFAULT_TICKRATE}, builder))
                                .executes(ctx -> setTickingRate(ctx.getSource(), FloatArgumentType.getFloat(ctx, "rate")))))
                .then(Commands.literal("step")
                        .executes(ctx -> step(ctx.getSource(), 1))
                        .then(Commands.literal("stop")
                                .executes(ctx -> stopStepping(ctx.getSource())))
                        .then(Commands.argument("time", TimeArgument.time(1))
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(new String[]{"1t", "1s"}, builder))
                                .executes(ctx -> step(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "time")))))
                .then(Commands.literal("sprint")
                        .then(Commands.literal("stop")
                                .executes(ctx -> stopSprinting(ctx.getSource())))
                        .then(Commands.argument("time", TimeArgument.time(1))
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(new String[]{"60s", "1d", "3d"}, builder))
                                .executes(ctx -> sprint(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "time")))))
                .then(Commands.literal("unfreeze")
                        .executes(ctx -> setFreeze(ctx.getSource(), false)))
                .then(Commands.literal("freeze")
                        .executes(ctx -> setFreeze(ctx.getSource(), true))));
    }

    private static String nanosToMilisString(long nanos) {
        return String.format(Locale.ROOT, "%.1f", (float) nanos / 1.0E6F);
    }

    /** 1.20.1 keeps the mean tick time in milliseconds; 1.20.3's query wants nanoseconds. */
    private static long averageTickTimeNanos(MinecraftServer server) {
        return (long) (server.getAverageTickTime() * 1.0E6F);
    }

    private static int setTickingRate(CommandSourceStack source, float rate) {
        ServerTickRateManager manager = TickRates.of(source.getServer());
        manager.setTickRate(rate);
        String text = String.format(Locale.ROOT, "%.1f", rate);
        source.sendSuccess(() -> message("commands.tick.rate.success", text), true);
        return (int) rate;
    }

    private static int tickQuery(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        ServerTickRateManager manager = TickRates.of(server);
        String average = nanosToMilisString(averageTickTimeNanos(server));
        float rate = manager.tickrate();
        String rateText = String.format(Locale.ROOT, "%.1f", rate);
        if (manager.isSprinting()) {
            source.sendSuccess(() -> message("commands.tick.status.sprinting"), false);
            source.sendSuccess(() -> message("commands.tick.query.rate.sprinting", rateText, average), false);
        } else {
            if (manager.isFrozen()) {
                source.sendSuccess(() -> message("commands.tick.status.frozen"), false);
            } else if (manager.nanosecondsPerTick() < averageTickTimeNanos(server)) {
                source.sendSuccess(() -> message("commands.tick.status.lagging"), false);
            } else {
                source.sendSuccess(() -> message("commands.tick.status.running"), false);
            }
            String target = nanosToMilisString(manager.nanosecondsPerTick());
            source.sendSuccess(() -> message("commands.tick.query.rate.running", rateText, average, target), false);
        }

        long[] samples = Arrays.copyOf(server.tickTimes, server.tickTimes.length);
        Arrays.sort(samples);
        String p50 = nanosToMilisString(samples[samples.length / 2]);
        String p95 = nanosToMilisString(samples[(int) ((double) samples.length * 0.95D)]);
        String p99 = nanosToMilisString(samples[(int) ((double) samples.length * 0.99D)]);
        source.sendSuccess(() -> message("commands.tick.query.percentiles", p50, p95, p99, samples.length), false);
        return (int) rate;
    }

    private static int sprint(CommandSourceStack source, int ticks) {
        boolean interrupted = TickRates.of(source.getServer()).requestGameToSprint(ticks);
        if (interrupted) {
            source.sendSuccess(() -> message("commands.tick.sprint.stop.success"), true);
        }
        source.sendSuccess(() -> message("commands.tick.status.sprinting"), true);
        return 1;
    }

    private static int setFreeze(CommandSourceStack source, boolean frozen) {
        ServerTickRateManager manager = TickRates.of(source.getServer());
        if (frozen) {
            if (manager.isSprinting()) manager.stopSprinting();
            if (manager.isSteppingForward()) manager.stopStepping();
        }
        manager.setFrozen(frozen);
        if (frozen) {
            source.sendSuccess(() -> message("commands.tick.status.frozen"), true);
        } else {
            source.sendSuccess(() -> message("commands.tick.status.running"), true);
        }
        return frozen ? 1 : 0;
    }

    private static int step(CommandSourceStack source, int ticks) {
        ServerTickRateManager manager = TickRates.of(source.getServer());
        boolean stepped = manager.stepGameIfPaused(ticks);
        if (stepped) {
            source.sendSuccess(() -> message("commands.tick.step.success", ticks), true);
        } else {
            source.sendFailure(message("commands.tick.step.fail"));
        }
        return 1;
    }

    private static int stopStepping(CommandSourceStack source) {
        ServerTickRateManager manager = TickRates.of(source.getServer());
        if (manager.stopStepping()) {
            source.sendSuccess(() -> message("commands.tick.step.stop.success"), true);
            return 1;
        }
        source.sendFailure(message("commands.tick.step.stop.fail"));
        return 0;
    }

    private static int stopSprinting(CommandSourceStack source) {
        ServerTickRateManager manager = TickRates.of(source.getServer());
        if (manager.stopSprinting()) {
            source.sendSuccess(() -> message("commands.tick.sprint.stop.success"), true);
            return 1;
        }
        source.sendFailure(message("commands.tick.sprint.stop.fail"));
        return 0;
    }
}
