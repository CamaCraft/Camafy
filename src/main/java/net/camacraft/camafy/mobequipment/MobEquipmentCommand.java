package net.camacraft.camafy.mobequipment;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.List;

/**
 * {@code /mobequipment} (also {@code /camafy mobequipment}; 0.1.134, patch {@code mob_equipment}; permission
 * {@code camafy.command.mobequipment}, operator level 2): {@code list} the rules and how often they acted,
 * {@code reload} the file, {@code test <entity>} what the rules would do to that mob's equipment now (nothing is
 * changed; a rule with a chance says so).
 */
final class MobEquipmentCommand {
    static final String NODE = "command.mobequipment";
    static final int LEVEL = 2;

    private MobEquipmentCommand() {}

    static void init(IEventBus forge) {
        Permissions.entry(Camafy.MODID, NODE, LEVEL);
        forge.addListener((RegisterCommandsEvent e) -> register(e.getDispatcher()));
    }

    private static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("mobequipment").requires(Permissions.require(Camafy.MODID, NODE, LEVEL))
                .executes(ctx -> list(ctx.getSource()))
                .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))
                .then(Commands.literal("reload").executes(ctx -> reload(ctx.getSource())))
                .then(Commands.literal("test").then(Commands.argument("entity", EntityArgument.entity())
                        .executes(ctx -> test(ctx.getSource(), EntityArgument.getEntity(ctx, "entity"))))));
    }

    private static int list(CommandSourceStack source) {
        MobEquipmentRules rules = MobEquipment.rules();
        StringBuilder b = new StringBuilder();
        if (rules.isEmpty()) b.append("No mob equipment rules (config/").append(MobEquipment.FILE).append("): mobs spawn with what the game and its mods give them");
        else {
            b.append(rules.rules().size()).append(" mob equipment rule(s):");
            for (MobEquipmentRules.Rule r : rules.rules()) b.append("\n ").append(r.describe());
        }
        b.append("\nSince the server started: ").append(MobEquipment.done()).append(" mob(s) looked at, ").append(MobEquipment.changed()).append(" slot(s) changed");
        if (MobEquipment.done() > 0) b.append(String.format(java.util.Locale.ROOT, ", %.1f microseconds a mob", MobEquipment.nanos() / 1000.0 / MobEquipment.done()));
        if (!MobEquipment.problems().isEmpty()) b.append("\n").append(MobEquipment.problems().size()).append(" problem(s) in the file: /mobequipment reload names them");
        String text = b.toString();
        source.sendSuccess(() -> Component.literal(text), false);
        return rules.rules().size();
    }

    private static int reload(CommandSourceStack source) {
        boolean ok = MobEquipment.loadFile();
        List<String> problems = MobEquipment.problems();
        if (!ok) {
            source.sendFailure(Component.literal(problems.isEmpty() ? MobEquipment.FILE + " can't be read" : problems.get(0)));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Read " + MobEquipment.rules() + " from " + MobEquipment.FILE
                + (problems.isEmpty() ? "; mobs that spawn from now on follow them" : ", with " + problems.size() + " problem(s):")), true);
        for (String p : problems) source.sendFailure(Component.literal(" - " + p));
        return MobEquipment.rules().rules().size();
    }

    private static int test(CommandSourceStack source, Entity entity) throws CommandSyntaxException {
        if (!(entity instanceof LivingEntity living)) {
            source.sendFailure(Component.literal("That is no mob"));
            return 0;
        }
        MobEquipmentRules rules = MobEquipment.rules();
        StringBuilder b = new StringBuilder(String.valueOf(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()))).append(":");
        int acting = 0;
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack stack = living.getItemBySlot(slot);
            if (stack.isEmpty()) continue;
            b.append("\n ").append(slot.getName()).append(": ").append(BuiltInRegistries.ITEM.getKey(stack.getItem()));
            MobEquipmentRules.Rule r = rules.decide(stack.getItem(), entity.getType(), slot, entity.level());
            if (r == null) b.append(" (kept)");
            else {
                acting++;
                b.append(" -> ").append(r.replace == null ? "nothing" : String.valueOf(BuiltInRegistries.ITEM.getKey(r.replace)));
                if (r.chance < 1) b.append(" (chance ").append(r.chance).append(')');
                b.append("  [").append(r.item).append(']');
            }
        }
        if (acting == 0 && b.indexOf("\n") < 0) b.append(" wears and holds nothing");
        String text = b.toString();
        source.sendSuccess(() -> Component.literal(text + "\n(rules act as a mob spawns; this one keeps what it has)"), false);
        return acting;
    }
}
