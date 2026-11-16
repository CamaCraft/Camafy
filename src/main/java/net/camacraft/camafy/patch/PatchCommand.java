package net.camacraft.camafy.patch;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code /camafy patches}: every patch, whether it is on and why ({@link Patches}); {@code /camafy patches <id>} one of
 * them with what it does. Hover a line for the description. Since 0.1.110.
 */
public final class PatchCommand {
    private PatchCommand() {}

    public static LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal("patches")
                .requires(Permissions.require("camafy", "command.camafy.patches", 2))
                .executes(ctx -> list(ctx.getSource()))
                .then(Commands.argument("id", StringArgumentType.word())
                        .suggests((ctx, b) -> SharedSuggestionProvider.suggest(Patches.all().stream().map(Patches.Patch::id), b))
                        .executes(ctx -> one(ctx.getSource(), StringArgumentType.getString(ctx, "id"))));
    }

    private static int list(CommandSourceStack source) {
        int on = 0;
        for (Patches.Patch patch : Patches.all()) if (Patches.isOn(patch.id())) on++;
        MutableComponent out = Component.literal("Camafy's patches for other mods and the game: " + on + " of " + Patches.all().size() + " on ("
                + (Patches.patchesDisabled() ? "disablePatches = true" : "disablePatches = false") + ", " + Patches.settingsSource() + "; "
                + Patches.leftOutCount() + " mixins left out). Hover a patch for what it does; /camafy patches <id> for one.");
        String pending = pending();
        if (pending != null) out.append(Component.literal("\n" + pending).withStyle(ChatFormatting.YELLOW));
        for (Patches.Patch patch : Patches.all()) out.append(Component.literal("\n")).append(line(patch));
        source.sendSuccess(() -> out, false);
        return on;
    }

    private static int one(CommandSourceStack source, String id) {
        Patches.Patch patch = Patches.byId(id);
        if (patch == null) {
            source.sendFailure(Component.literal("Camafy has no patch named " + id + " (/camafy patches lists them)"));
            return 0;
        }
        Patches.Decision d = Patches.decision(id);
        int[] counts = Patches.mixinCounts(patch);
        StringBuilder text = new StringBuilder(patch.id()).append(": ").append(patch.description())
                .append("\n ").append(d.reason())
                .append("\n acts on: ").append(String.join(", ", patch.targets()));
        if (Patches.presentTarget(patch) == null) text.append(" (none installed: nothing to do)");
        if (!patch.mixins().isEmpty()) {
            text.append("\n mixins: ").append(patch.mixins().size()).append(" listed");
            if (counts[0] > 0) text.append(", ").append(counts[0]).append(" left out by the patch switch");
            if (counts[1] > 0) text.append(", ").append(counts[1]).append(" kept (the mod's own version checks follow)");
        }
        if (!patch.neededBy().isEmpty()) text.append("\n needed by: ").append(String.join(", ", patch.neededBy()));
        List<String> off = Patches.switchedOff(patch);
        if (!off.isEmpty()) text.append("\n also switched off by ").append(String.join(", ", off));
        source.sendSuccess(() -> Component.literal(text.toString()), false);
        return d.on() ? 1 : 0;
    }

    private static Component line(Patches.Patch patch) {
        Patches.Decision d = Patches.decision(patch.id());
        List<String> notes = new ArrayList<>();
        notes.add(d.reason().substring(d.reason().indexOf(':') + 1).trim());
        if (Patches.presentTarget(patch) == null) notes.add("no " + String.join("/", patch.targets()) + " installed");
        List<String> off = Patches.switchedOff(patch);
        if (!off.isEmpty()) notes.add("but " + String.join(", ", off));
        MutableComponent mark = Component.literal(d.on() ? " on  " : " off ").withStyle(d.on() ? ChatFormatting.GREEN : ChatFormatting.GRAY);
        return mark.append(Component.literal(patch.id()).withStyle(Style.EMPTY.withHoverEvent(
                        new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(patch.description())))))
                .append(Component.literal(": " + String.join("; ", notes)).withStyle(ChatFormatting.DARK_GRAY));
    }

    /** What the file says now when it differs from what this run read, or null. */
    private static String pending() {
        try {
            boolean disables = CamafyConfig.patchesFileDisables();
            List<String> notes = new ArrayList<>();
            if (disables != Patches.patchesDisabled()) notes.add("disablePatches = " + disables);
            for (String id : CamafyConfig.patchesFileEnabled()) {
                Patches.Decision d = Patches.byId(id) == null ? null : Patches.decision(id);
                if (d != null && !d.on() && !d.reason().contains("disabledPatches")) notes.add("enabledPatches has " + id);
            }
            for (String id : CamafyConfig.patchesFileDisabled()) {
                Patches.Decision d = Patches.byId(id) == null ? null : Patches.decision(id);
                if (d != null && d.on()) notes.add("disabledPatches has " + id);
            }
            return notes.isEmpty() ? null : "The file now says " + String.join(", ", notes) + ": restart to apply.";
        } catch (RuntimeException e) {
            return null;
        }
    }
}
