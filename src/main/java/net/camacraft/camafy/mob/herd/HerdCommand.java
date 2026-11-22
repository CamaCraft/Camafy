package net.camacraft.camafy.mob.herd;

import com.mojang.brigadier.CommandDispatcher;
import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;

/**
 * {@code /herds} (0.1.112, permission {@code camafy.command.herds}, level 2): the herds in force, {@code reload} to
 * re-read {@code config/camafy-herds.json} (mobs already in the worlds join their new herds), and {@code of <mob>}
 * for one mob's herd, what it is doing and who leads it (0.1.114).
 */
final class HerdCommand {
    private HerdCommand() {}

    static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("herds")
                .requires(Permissions.require("camafy", "command.herds", 2))
                .executes(ctx -> {
                    String on = "herd_panic " + (Patches.isOn(Herds.PANIC) ? "on" : "off") + ", herd_fight_back " + (Patches.isOn(Herds.FIGHT) ? "on" : "off");
                    int[] c = Herds.counts();
                    String text = "Herds (" + on + "; since the start " + c[0] + " alarmed, " + c[1] + " charges, " + c[2] + " blows):\n" + HerdRules.describe();
                    ctx.getSource().sendSuccess(() -> Component.literal(text), false);
                    return HerdRules.groups().size();
                })
                .then(Commands.literal("reload").executes(ctx -> {
                    String line = HerdRules.reload();
                    int joined = Herds.rejoinLoaded(ctx.getSource().getServer());
                    ctx.getSource().sendSuccess(() -> Component.literal(line + "; " + joined + " mobs in the worlds joined a herd"), true);
                    return 1;
                }))
                .then(Commands.literal("of").then(Commands.argument("mob", EntityArgument.entity()).executes(ctx -> {
                    Entity e = EntityArgument.getEntity(ctx, "mob");
                    String id = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString();
                    String text;
                    if (!(e instanceof Mob mob) || !Herds.member(mob)) {
                        text = id + " is in no herd";
                    } else {
                        Mob lead = Herds.leaderOf(mob);
                        String leader = lead == null ? "" : lead == mob ? (Herds.panicking(mob) ? ", leads its herd" : ", would lead its herd")
                                : (Herds.panicking(mob) ? ", follows " : ", would follow ") + BuiltInRegistries.ENTITY_TYPE.getKey(lead.getType()).getPath() + "#" + lead.getId();
                        text = id + " is in the herd '" + Herds.herdName(mob) + "'" + (Herds.charging(mob) ? ", charging" : Herds.panicking(mob) ? ", running" : ", calm")
                                + leader + (Herds.hitsLanded(mob) > 0 ? ", " + Herds.hitsLanded(mob) + " blows landed" : "");
                    }
                    ctx.getSource().sendSuccess(() -> Component.literal(text), false);
                    return 1;
                }))));
    }
}
