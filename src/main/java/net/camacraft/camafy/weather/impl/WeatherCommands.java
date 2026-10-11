package net.camacraft.camafy.weather.impl;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.camacraft.camafy.weather.CellSpec;
import net.camacraft.camafy.weather.LocalWeather;
import net.camacraft.camafy.weather.VanillaWeather;
import net.camacraft.camafy.weather.WeatherCell;
import net.camacraft.camafy.weather.WeatherEvent;
import net.camacraft.camafy.weather.WeatherType;
import net.camacraft.camafy.weather.Weathers;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.TimeArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Local weather joins vanilla's {@code /weather} (Brigadier merges nodes registered under the same
 * literal; vanilla's op level 2 is kept):
 * <pre>
 * /weather clear [duration] [all|here]      clear the sky: the background as vanilla's, every cell ended
 *                                           (all, the default) or those over you (here), and nothing
 *                                           starts on its own for the duration (vanilla's own random
 *                                           0.5 to 7.5 days when none is given)
 * /weather clear &lt;type&gt; [all|here]          end the cells of one type, everywhere or over you
 * /weather rain|thunder [duration]          vanilla's: the global (background) rain or storm
 * /weather rain|thunder [duration] all      the same, spelled out
 * /weather rain|thunder [duration] here     a local rain or thunderstorm cell over you (the type that
 *                                           stands in for vanilla's, More Weathers' if it is installed)
 * /weather &lt;type&gt; [duration] [here]         start a cell over you (the type's default size and life)
 * /weather &lt;type&gt; [duration] all            start one over every player in the dimension
 * /weather &lt;type&gt; &lt;duration&gt; &lt;pos&gt; [radius]  start one at a place
 * /weather here                             the weather at your position
 * /weather list                             the cells in this dimension, nearest first
 * /weather influence ...                    the atmospheric influences (see {@link InfluenceCommands})
 * </pre>
 * Literals win over the {@code <type>} argument, so {@code /weather clear 100} is a duration and
 * {@code /weather clear rain} a type; a type can be named without its namespace when the path is
 * unique. A clear's calm only stops weather from starting on its own: {@code /weather <type>} and
 * the API still start cells, and {@code /weather rain|thunder} ends the calm.
 */
public final class WeatherCommands {
    private static final DynamicCommandExceptionType UNKNOWN_TYPE =
            new DynamicCommandExceptionType(id -> Component.literal("Unknown weather type: " + id));

    private static final SuggestionProvider<CommandSourceStack> TYPES = (ctx, builder) ->
            SharedSuggestionProvider.suggestResource(Weathers.types().stream().map(WeatherType::id), builder);

    /**
     * A cell's duration: TimeArgument's own completion (the units after a number), and with nothing typed yet a few
     * examples, so the slot after a type shows that a duration goes there (only {@code all | here} did, 2026-10-10).
     */
    private static final SuggestionProvider<CommandSourceStack> DURATIONS = (ctx, builder) ->
            builder.getRemaining().isEmpty() ? SharedSuggestionProvider.suggest(new String[]{"60s", "300s", "600s", "1d"}, builder)
                    : TimeArgument.time(1).listSuggestions(ctx, builder);

    /** A cell's radius in blocks: a few examples. */
    private static final SuggestionProvider<CommandSourceStack> RADII = (ctx, builder) ->
            SharedSuggestionProvider.suggest(new String[]{"64", "128", "256"}, builder);

    /** Everywhere in the dimension, or only what covers the executor. */
    private enum Scope { ALL, HERE }

    private WeatherCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("weather").requires(s -> s.hasPermission(2))
                .then(Commands.literal("here").executes(ctx -> here(ctx.getSource())))
                .then(InfluenceCommands.node())
                .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))
                .then(Commands.literal("clear")
                        .executes(ctx -> clear(ctx.getSource(), -1, Scope.ALL))
                        .then(Commands.literal("all").executes(ctx -> clear(ctx.getSource(), -1, Scope.ALL)))
                        .then(Commands.literal("here").executes(ctx -> clear(ctx.getSource(), -1, Scope.HERE)))
                        // vanilla's own "duration" node; Brigadier merges these children into it
                        .then(Commands.argument("duration", TimeArgument.time(1))
                                .executes(ctx -> clear(ctx.getSource(), duration(ctx), Scope.ALL))
                                .then(Commands.literal("all").executes(ctx -> clear(ctx.getSource(), duration(ctx), Scope.ALL)))
                                .then(Commands.literal("here").executes(ctx -> clear(ctx.getSource(), duration(ctx), Scope.HERE))))
                        .then(Commands.argument("type", ResourceLocationArgument.id()).suggests(TYPES)
                                .executes(ctx -> clearType(ctx, Scope.ALL))
                                .then(Commands.literal("all").executes(ctx -> clearType(ctx, Scope.ALL)))
                                .then(Commands.literal("here").executes(ctx -> clearType(ctx, Scope.HERE)))))
                .then(vanillaLike("rain", VanillaWeather.RAIN))
                .then(vanillaLike("thunder", VanillaWeather.THUNDER))
                .then(Commands.argument("type", ResourceLocationArgument.id()).suggests(TYPES)
                        .executes(ctx -> start(ctx, null, Scope.HERE))
                        .then(Commands.literal("all").executes(ctx -> start(ctx, null, Scope.ALL)))
                        .then(Commands.literal("here").executes(ctx -> start(ctx, null, Scope.HERE)))
                        .then(Commands.argument("duration", TimeArgument.time(1)).suggests(DURATIONS)
                                .executes(ctx -> start(ctx, duration(ctx), Scope.HERE))
                                .then(Commands.literal("all").executes(ctx -> start(ctx, duration(ctx), Scope.ALL)))
                                .then(Commands.literal("here").executes(ctx -> start(ctx, duration(ctx), Scope.HERE)))
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ctx -> startAt(ctx, duration(ctx), BlockPosArgument.getBlockPos(ctx, "pos"), null))
                                        .then(Commands.argument("radius", DoubleArgumentType.doubleArg(1.0, 100000.0)).suggests(RADII)
                                                .executes(ctx -> startAt(ctx, duration(ctx), BlockPosArgument.getBlockPos(ctx, "pos"),
                                                        DoubleArgumentType.getDouble(ctx, "radius"))))))));
    }

    /**
     * {@code /weather rain|thunder}: vanilla's node keeps its own executes (the global weather); these
     * add {@code all} (the same, spelled out) and {@code here} (a local cell of the type that stands in
     * for vanilla's) with and without a duration.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> vanillaLike(String literal, VanillaWeather weather) {
        return Commands.literal(literal)
                .then(Commands.literal("all").executes(ctx -> global(ctx.getSource(), weather, -1)))
                .then(Commands.literal("here").executes(ctx -> local(ctx.getSource(), weather, null)))
                .then(Commands.argument("duration", TimeArgument.time(1))
                        .then(Commands.literal("all").executes(ctx -> global(ctx.getSource(), weather, duration(ctx))))
                        .then(Commands.literal("here").executes(ctx -> local(ctx.getSource(), weather, duration(ctx)))));
    }

    private static int duration(CommandContext<CommandSourceStack> ctx) {
        return IntegerArgumentType.getInteger(ctx, "duration");
    }

    /** The type argument, accepting a bare path when exactly one registered type has it. */
    private static WeatherType type(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ResourceLocation id = ResourceLocationArgument.getId(ctx, "type");
        WeatherType type = Weathers.type(id).orElse(null);
        if (type == null && "minecraft".equals(id.getNamespace())) {
            for (WeatherType t : Weathers.types()) {
                if (t.id().getPath().equals(id.getPath())) {
                    if (type != null) throw UNKNOWN_TYPE.create(id.getPath() + " (ambiguous: add the namespace)");
                    type = t;
                }
            }
        }
        if (type == null) throw UNKNOWN_TYPE.create(id);
        return type;
    }

    // ---- clearing -------------------------------------------------------------------------------

    /**
     * Vanilla's clear (the background), every cell ended or those over the executor, and a calm for
     * the duration (vanilla's random clear time, 0.5 to 7.5 days, when none is given).
     */
    private static int clear(CommandSourceStack source, int duration, Scope scope) {
        ServerLevel level = source.getLevel();
        int ticks = duration > 0 ? duration : ServerLevel.RAIN_DELAY.sample(level.getRandom());
        level.setWeatherParameters(ticks, 0, false, false);
        LevelWeather lw = LevelWeather.of(level);
        int ended = scope == Scope.HERE ? endOver(lw, source.getPosition(), null) : lw.endAll(null, WeatherEvent.Cause.COMMAND);
        lw.calm(ticks);
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Clear weather in %s for %s: ended %d cell(s) %s; nothing starts on its own until then",
                level.dimension().location(), duration(ticks), ended, scope == Scope.HERE ? "here" : "everywhere")), true);
        return ended;
    }

    /** Ends the cells of one type, everywhere or over the executor; the background and the calm are untouched. */
    private static int clearType(CommandContext<CommandSourceStack> ctx, Scope scope) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        WeatherType type = type(ctx);
        LevelWeather lw = LevelWeather.of(source.getLevel());
        int ended = scope == Scope.HERE ? endOver(lw, source.getPosition(), type.id()) : lw.endAll(type.id(), WeatherEvent.Cause.COMMAND);
        source.sendSuccess(() -> Component.literal("Ended " + ended + " " + type.id() + " cell(s)" + (scope == Scope.HERE ? " here" : "")), true);
        return ended;
    }

    private static int endOver(LevelWeather lw, Vec3 p, @Nullable ResourceLocation type) {
        int n = 0;
        for (CellImpl c : new ArrayList<>(lw.cells())) {
            if (c.ending() || (type != null && !type.equals(c.typeId()))) continue;
            if (c.covers(p.x, p.y, p.z)) {
                lw.end(c, WeatherEvent.Cause.COMMAND);
                n++;
            }
        }
        return n;
    }

    // ---- rain and thunder -----------------------------------------------------------------------

    /** Vanilla's global rain or storm ({@code all}); a calm ends, the admin asked for weather. */
    private static int global(CommandSourceStack source, VanillaWeather weather, int duration) {
        ServerLevel level = source.getLevel();
        boolean thunder = weather == VanillaWeather.THUNDER;
        int ticks = duration > 0 ? duration : (thunder ? ServerLevel.THUNDER_DURATION : ServerLevel.RAIN_DURATION).sample(level.getRandom());
        level.setWeatherParameters(0, ticks, true, thunder);
        LevelWeather.of(level).calm(0);
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Set the weather to %s for %s everywhere in %s",
                thunder ? "thunder" : "rain", duration(ticks), level.dimension().location())), true);
        return 1;
    }

    /** A local cell of the type standing in for vanilla's rain or storm, over the executor ({@code here}). */
    private static int local(CommandSourceStack source, VanillaWeather weather, @Nullable Integer duration) {
        WeatherType type = Weathers.typeLike(weather).orElse(null);
        if (type == null) {
            source.sendFailure(Component.literal("No local " + (weather == VanillaWeather.THUNDER ? "thunderstorm" : "rain")
                    + " type is registered (More Weathers adds one); /weather " + (weather == VanillaWeather.THUNDER ? "thunder" : "rain")
                    + " all sets vanilla's global weather"));
            return 0;
        }
        return startCell(source, type, duration, source.getPosition(), null);
    }

    // ---- starting cells -------------------------------------------------------------------------

    private static int start(CommandContext<CommandSourceStack> ctx, @Nullable Integer duration, Scope scope) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        WeatherType type = type(ctx);
        if (scope == Scope.HERE) return startCell(source, type, duration, source.getPosition(), null);
        // one over every player, players already under one of these skipped
        ServerLevel level = source.getLevel();
        List<Vec3> placed = new ArrayList<>();
        int started = 0;
        for (ServerPlayer player : level.players()) {
            Vec3 at = player.position();
            boolean covered = false;
            for (Vec3 p : placed) {
                if (p.distanceToSqr(at) < type.maxRadius() * type.maxRadius()) { covered = true; break; }
            }
            if (covered) continue;
            CellSpec spec = CellSpec.of(type).at(at.x, at.z);
            if (duration != null) spec.duration(duration);
            CellImpl cell = LevelWeather.of(level).spawn(spec, WeatherEvent.Cause.COMMAND);
            if (cell != null) {
                started++;
                placed.add(at);
            }
        }
        int n = started;
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Started %d %s cell(s) over the %d player(s) in %s",
                n, type.id(), level.players().size(), level.dimension().location())), true);
        return started;
    }

    private static int startAt(CommandContext<CommandSourceStack> ctx, int duration, BlockPos pos, @Nullable Double radius) throws CommandSyntaxException {
        return startCell(ctx.getSource(), type(ctx), duration, Vec3.atBottomCenterOf(pos), radius);
    }

    private static int startCell(CommandSourceStack source, WeatherType type, @Nullable Integer duration, Vec3 at, @Nullable Double radius) {
        ServerLevel level = source.getLevel();
        CellSpec spec = CellSpec.of(type).at(at.x, at.z);
        if (duration != null) spec.duration(duration);
        if (radius != null) spec.radius(radius);
        CellImpl cell = LevelWeather.of(level).spawn(spec, WeatherEvent.Cause.COMMAND);
        if (cell == null) {
            source.sendFailure(Component.literal("Another mod stopped the " + type.id() + " cell from starting"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Started %s #%d at %.0f, %.0f, radius %.0f, for %s",
                type.id(), cell.id(), cell.x(), cell.z(), cell.radius(), duration(cell.remaining()))), true);
        return 1;
    }

    // ---- looking --------------------------------------------------------------------------------

    private static int here(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        Vec3 p = source.getPosition();
        LocalWeather w = Weathers.at(level, p.x, p.y, p.z);
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Weather at %.0f, %.0f, %.0f in %s: background %s, %d cell(s)%s",
                p.x, p.y, p.z, level.dimension().location(), w.background().name().toLowerCase(Locale.ROOT), w.cells().size(), calmNote(level))), false);
        for (LocalWeather.Sample s : w.cells()) {
            WeatherCell c = s.cell();
            int remaining = c instanceof CellImpl impl ? impl.remaining() : -1;
            source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "  %s #%d: intensity %.2f, %.0f blocks inside its edge, %s%s",
                    c.typeId(), c.id(), s.intensity(), c.insideBy(p.x, p.z), duration(remaining), c.ending() ? " (ending)" : "")), false);
        }
        Vec3 wind = w.wind();
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "  rain %.2f%s, thunder %.2f%s, falls %s, sky darkening %.2f, %s, wind %.1f m/s (%.1f, %.1f, %.1f)",
                w.rainLevel(), w.isRaining() ? " (raining)" : "", w.thunderLevel(), w.isThundering() ? " (thundering)" : "",
                w.precipitation().name().toLowerCase(Locale.ROOT), w.skyDarkening(), w.exposed() ? "under open sky" : "sheltered",
                wind.length(), wind.x, wind.y, wind.z)), false);
        return w.cells().size();
    }

    private static int list(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        Vec3 p = source.getPosition();
        List<CellImpl> cells = new ArrayList<>(LevelWeather.of(level).cells());
        cells.sort(Comparator.comparingDouble(c -> -c.insideBy(p.x, p.z)));
        source.sendSuccess(() -> Component.literal(cells.size() + " weather cell(s) in " + level.dimension().location()
                + calmNote(level) + (cells.isEmpty() ? "" : ", nearest first:")), false);
        for (CellImpl c : cells) {
            double edge = -c.insideBy(p.x, p.z);
            source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "  %s #%d at %.0f, %.0f r=%.0f: %s, %s left, intensity %.2f%s",
                    c.typeId(), c.id(), c.x(), c.z(), c.radius(), edge <= 0 ? "you are inside" : String.format(Locale.ROOT, "%.0f blocks away", edge),
                    duration(c.remaining()), c.peakIntensity(), c.ending() ? " (ending)" : "")), false);
        }
        return cells.size();
    }

    private static String calmNote(ServerLevel level) {
        int calm = LevelWeather.of(level).calmRemaining();
        return calm > 0 ? ", calm for " + duration(calm) + " (nothing starts on its own)" : "";
    }

    static String duration(int ticks) {
        if (ticks < 0) return "until ended";
        int s = ticks / 20;
        if (s >= 3600) return String.format(Locale.ROOT, "%dh %02dm", s / 3600, (s / 60) % 60);
        if (s >= 60) return String.format(Locale.ROOT, "%dm %02ds", s / 60, s % 60);
        return s + "s";
    }
}
