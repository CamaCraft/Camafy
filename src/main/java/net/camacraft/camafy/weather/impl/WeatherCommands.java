package net.camacraft.camafy.weather.impl;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.camacraft.camafy.weather.CellSpec;
import net.camacraft.camafy.weather.LocalWeather;
import net.camacraft.camafy.weather.WeatherCell;
import net.camacraft.camafy.weather.WeatherEvent;
import net.camacraft.camafy.weather.WeatherType;
import net.camacraft.camafy.weather.Weathers;
import net.camacraft.camafy.weather.Wind;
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
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Local weather joins vanilla's {@code /weather} (Brigadier merges nodes registered under the same
 * literal; vanilla's own children and its op level 2 are untouched):
 * <pre>
 * /weather clear|rain|thunder [duration]        vanilla: the background weather
 * /weather &lt;type&gt; [duration] [pos] [radius]      start a cell (at the executor, the type's default size and life)
 * /weather here                                 the weather at your position
 * /weather list                                 the cells in this dimension, nearest first
 * /weather clear here                           end the cells covering your position
 * /weather clear all [type]                     end every cell (of a type)
 * </pre>
 * Literals win over the {@code <type>} argument, so {@code /weather clear 100} still parses as
 * vanilla's clear with a duration, and no type id can shadow vanilla's subcommands. A type can be
 * named without its namespace when the path is unique.
 */
public final class WeatherCommands {
    private static final DynamicCommandExceptionType UNKNOWN_TYPE =
            new DynamicCommandExceptionType(id -> Component.literal("Unknown weather type: " + id));

    private static final SuggestionProvider<CommandSourceStack> TYPES = (ctx, builder) ->
            SharedSuggestionProvider.suggestResource(Weathers.types().stream().map(WeatherType::id), builder);

    private WeatherCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("weather").requires(s -> s.hasPermission(2))
                .then(Commands.literal("here").executes(ctx -> here(ctx.getSource())))
                .then(InfluenceCommands.node())
                .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))
                .then(Commands.literal("clear")
                        .then(Commands.literal("here").executes(ctx -> clearHere(ctx.getSource())))
                        .then(Commands.literal("all").executes(ctx -> clearAll(ctx.getSource(), null))
                                .then(Commands.argument("type", ResourceLocationArgument.id()).suggests(TYPES)
                                        .executes(ctx -> clearAll(ctx.getSource(), type(ctx))))))
                .then(Commands.argument("type", ResourceLocationArgument.id()).suggests(TYPES)
                        .executes(ctx -> start(ctx, null, null, null))
                        .then(Commands.argument("duration", TimeArgument.time(1))
                                .executes(ctx -> start(ctx, IntegerArgumentType.getInteger(ctx, "duration"), null, null))
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ctx -> start(ctx, IntegerArgumentType.getInteger(ctx, "duration"), BlockPosArgument.getBlockPos(ctx, "pos"), null))
                                        .then(Commands.argument("radius", DoubleArgumentType.doubleArg(1.0, 100000.0))
                                                .executes(ctx -> start(ctx, IntegerArgumentType.getInteger(ctx, "duration"), BlockPosArgument.getBlockPos(ctx, "pos"),
                                                        DoubleArgumentType.getDouble(ctx, "radius"))))))));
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

    private static int start(CommandContext<CommandSourceStack> ctx, @Nullable Integer duration, @Nullable BlockPos pos, @Nullable Double radius) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        WeatherType type = type(ctx);
        ServerLevel level = source.getLevel();
        Vec3 at = pos != null ? Vec3.atBottomCenterOf(pos) : source.getPosition();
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

    private static int here(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        Vec3 p = source.getPosition();
        LocalWeather w = Weathers.at(level, p.x, p.y, p.z);
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Weather at %.0f, %.0f, %.0f in %s: background %s, %d cell(s)",
                p.x, p.y, p.z, level.dimension().location(), w.background().name().toLowerCase(Locale.ROOT), w.cells().size())), false);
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
                + (cells.isEmpty() ? "" : ", nearest first:")), false);
        for (CellImpl c : cells) {
            double edge = -c.insideBy(p.x, p.z);
            source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "  %s #%d at %.0f, %.0f r=%.0f: %s, %s left, intensity %.2f%s",
                    c.typeId(), c.id(), c.x(), c.z(), c.radius(), edge <= 0 ? "you are inside" : String.format(Locale.ROOT, "%.0f blocks away", edge),
                    duration(c.remaining()), c.peakIntensity(), c.ending() ? " (ending)" : "")), false);
        }
        return cells.size();
    }

    private static int clearHere(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        Vec3 p = source.getPosition();
        int n = 0;
        for (CellImpl c : new ArrayList<>(LevelWeather.of(level).cells())) {
            if (!c.ending() && c.covers(p.x, p.y, p.z)) {
                LevelWeather.of(level).end(c, WeatherEvent.Cause.COMMAND);
                n++;
            }
        }
        int ended = n;
        source.sendSuccess(() -> Component.literal("Ended " + ended + " weather cell(s) here"), true);
        return n;
    }

    private static int clearAll(CommandSourceStack source, @Nullable WeatherType type) {
        int n = LevelWeather.of(source.getLevel()).endAll(type == null ? null : type.id(), WeatherEvent.Cause.COMMAND);
        source.sendSuccess(() -> Component.literal("Ended " + n + " weather cell(s)" + (type == null ? "" : " of " + type.id())), true);
        return n;
    }

    static String duration(int ticks) {
        if (ticks < 0) return "until ended";
        int s = ticks / 20;
        if (s >= 3600) return String.format(Locale.ROOT, "%dh %02dm", s / 3600, (s / 60) % 60);
        if (s >= 60) return String.format(Locale.ROOT, "%dm %02ds", s / 60, s % 60);
        return s + "s";
    }
}
