package net.camacraft.camafy.compat.thirst.purity;

import com.mojang.brigadier.CommandDispatcher;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.thirst.LiquidDrinks;
import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * {@code /waterpurity}: the rule of {@code config/camafy-waterpurity.json} that holds where the sender stands, and for
 * the water they look at (or stand in) its purity with and without the rules. {@code /waterpurity reload} reads the
 * file again on this server. Node {@code camafy.command.waterpurity} (level 2). Only with the patch on.
 */
final class WaterPurityCommand {
    private WaterPurityCommand() {}

    static void init(IEventBus forge) {
        forge.addListener((RegisterCommandsEvent e) -> {
            if (Patches.isOn(WaterPurityByPlace.PATCH)) register(e.getDispatcher());
        });
    }

    private static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("waterpurity").requires(Permissions.require(Camafy.MODID, "command.waterpurity", 2))
                .executes(c -> here(c.getSource()))
                .then(Commands.literal("reload").executes(c -> reload(c.getSource()))));
    }

    private static int reload(CommandSourceStack source) {
        WaterPurityRules read = WaterPurityByPlace.reload();
        for (String problem : read.problems()) source.sendFailure(Component.literal(WaterPurityByPlace.FILE + ": " + problem));
        source.sendSuccess(() -> Component.literal("Water purity: " + read.rules().size() + " rule(s) read from config/" + WaterPurityByPlace.FILE
                + " (this server; clients read their own copy at start)."), true);
        return read.rules().size();
    }

    private static int here(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        ServerPlayer player = source.getPlayer();
        BlockPos pos = BlockPos.containing(source.getPosition());
        if (player != null) {
            BlockPos looked = LiquidDrinks.lookedAtLiquid(player);
            if (looked != null && level.getFluidState(looked).is(FluidTags.WATER)) pos = looked;
        }
        if (!level.isLoaded(pos)) {
            source.sendFailure(Component.literal("That place is not loaded."));
            return 0;
        }
        WaterPurityByPlace.Answer answer = WaterPurityByPlace.explain(level, pos);
        String biome = answer.biome() == null ? "unknown biome" : answer.biome().unwrapKey().map(k -> k.location().toString()).orElse("unnamed biome");
        WaterPurityRules.Rule rule = answer.rule();
        String ruleText = rule == null ? "no rule fits, Thirst Was Taken decides"
                : rule.source() + " (" + rule.effect().name().toLowerCase(java.util.Locale.ROOT) + " "
                + (rule.effect() == WaterPurityRules.Effect.SHIFT ? (rule.value() > 0 ? "+" : "") + rule.value() : WaterPurityRules.name(rule.value())) + ")";
        String line = "Water purity at " + pos.toShortString() + " in " + level.dimension().location() + ", " + biome + ", Y " + answer.y() + ": " + ruleText + ".";
        int result = -1;
        if (level.getFluidState(pos).is(FluidTags.WATER)) {
            int mod = WaterPurityByPlace.modAnswer(level, pos);
            result = WaterPurityByPlace.adjust(level, pos, mod);
            line += " This water: " + WaterPurityRules.name(result) + (mod < 0 ? "" : " (Thirst Was Taken alone: " + WaterPurityRules.name(mod) + ").");
        } else {
            line += " Look at water or stand in it for its purity.";
        }
        String text = line;
        source.sendSuccess(() -> Component.literal(text), false);
        return result + 1;
    }
}
