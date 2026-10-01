package net.camacraft.camafy.weather.impl;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.weather.Influences;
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

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * {@code /weather influence ...}: the atmospheric influences ({@link Influences}), for testing what
 * a weather does with them without waiting for a meteor.
 * <ul>
 *   <li>{@code /weather influence list}: every source in this dimension, with what is left of it;</li>
 *   <li>{@code /weather influence here}: the sum of each kind at the command's position;</li>
 *   <li>{@code /weather influence <kind> <strength> <duration> [<pos> <radius>]}: publishes a source
 *   (owner {@code camafy:command}) at the position (default: here, radius 300), or everywhere with
 *   {@code /weather influence <kind> <strength> <duration> everywhere};</li>
 *   <li>{@code /weather influence clear}: removes every source in this dimension.</li>
 * </ul>
 */
public final class InfluenceCommands {
    public static final ResourceLocation OWNER = Camafy.id("command");
    private static final SuggestionProvider<CommandSourceStack> KINDS = (ctx, builder) -> SharedSuggestionProvider.suggestResource(
            Stream.of(Influences.CONTAMINATION, Influences.DUST, Influences.HEAT, Influences.COOLING, Influences.IONIZATION), builder);

    private InfluenceCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal("influence")
                .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))
                .then(Commands.literal("here").executes(ctx -> here(ctx.getSource())))
                .then(Commands.literal("clear").executes(ctx -> clear(ctx.getSource())))
                .then(Commands.argument("kind", ResourceLocationArgument.id()).suggests(KINDS)
                        .then(Commands.argument("strength", FloatArgumentType.floatArg(0.0F, 100.0F))
                                .then(Commands.argument("duration", TimeArgument.time(1))
                                        .executes(ctx -> publish(ctx, null, 300.0, false))
                                        .then(Commands.literal("everywhere").executes(ctx -> publish(ctx, null, 0.0, true)))
                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                .executes(ctx -> publish(ctx, BlockPosArgument.getSpawnablePos(ctx, "pos"), 300.0, false))
                                                .then(Commands.argument("radius", DoubleArgumentType.doubleArg(1.0, 100000.0))
                                                        .executes(ctx -> publish(ctx, BlockPosArgument.getSpawnablePos(ctx, "pos"),
                                                                DoubleArgumentType.getDouble(ctx, "radius"), false)))))));
    }

    private static int publish(CommandContext<CommandSourceStack> ctx, @Nullable BlockPos pos, double radius, boolean everywhere) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        ResourceLocation kind = ResourceLocationArgument.getId(ctx, "kind");
        float strength = FloatArgumentType.getFloat(ctx, "strength");
        int duration = ctx.getArgument("duration", Integer.class);
        Influences.Source s;
        if (everywhere) {
            s = Influences.publishEverywhere(level, OWNER, kind, strength, duration);
            source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Published %s %.2f everywhere for %s", kind, strength, ticks(duration))), true);
        } else {
            Vec3 at = pos != null ? Vec3.atBottomCenterOf(pos) : source.getPosition();
            s = Influences.publish(level, OWNER, kind, at.x, at.z, radius, strength, duration);
            source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Published %s %.2f at %.0f, %.0f, radius %.0f, for %s",
                    kind, strength, at.x, at.z, radius, ticks(duration))), true);
        }
        return s != null ? 1 : 0;
    }

    private static int list(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        List<Influences.Source> sources = Influences.sources(level);
        long now = level.getGameTime();
        source.sendSuccess(() -> Component.literal(sources.size() + " influence source(s) in " + level.dimension().location()), false);
        for (Influences.Source s : sources) {
            source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "  %s by %s: %.2f of %.2f left, %s, %s",
                    s.kind(), s.owner(), s.strengthAt(now), s.strength(),
                    s.everywhere() ? "everywhere" : String.format(Locale.ROOT, "at %.0f, %.0f r=%.0f", s.x(), s.z(), s.radius()),
                    s.lifetime() < 0 ? "until retracted" : ticks(s.remaining(now)) + " left")), false);
        }
        return sources.size();
    }

    private static int here(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        Vec3 at = source.getPosition();
        List<ResourceLocation> kinds = List.of(Influences.CONTAMINATION, Influences.DUST, Influences.HEAT, Influences.COOLING, Influences.IONIZATION);
        StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "Influences at %.0f, %.0f:", at.x, at.z));
        int n = 0;
        for (ResourceLocation kind : kinds) {
            float v = Influences.at(level, kind, at.x, at.z);
            if (v > 0.0F) {
                sb.append(String.format(Locale.ROOT, " %s %.2f", kind.getPath(), v));
                n++;
            }
        }
        for (Influences.Source s : Influences.sources(level)) {
            if (kinds.contains(s.kind())) continue;
            float v = Influences.at(level, s.kind(), at.x, at.z);
            if (v > 0.0F) {
                sb.append(String.format(Locale.ROOT, " %s %.2f", s.kind(), v));
                n++;
            }
        }
        if (n == 0) sb.append(" none");
        source.sendSuccess(() -> Component.literal(sb.toString()), false);
        return n;
    }

    private static int clear(CommandSourceStack source) {
        int n = Influences.clear(source.getLevel());
        source.sendSuccess(() -> Component.literal("Removed " + n + " influence source(s)"), true);
        return n;
    }

    private static String ticks(long ticks) {
        if (ticks < 0) return "ever";
        if (ticks >= 24000) return String.format(Locale.ROOT, "%.1f days", ticks / 24000.0);
        if (ticks >= 1200) return String.format(Locale.ROOT, "%.1f min", ticks / 1200.0);
        return ticks / 20 + " s";
    }
}
