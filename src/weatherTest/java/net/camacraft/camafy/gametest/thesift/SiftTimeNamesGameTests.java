package net.camacraft.camafy.gametest.thesift;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.tree.CommandNode;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.thesift.SiftTimeNames;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

/**
 * Patch {@code sift_time_names} (0.1.138) without The Sift: a {@code /time} tree built as vanilla's and The Sift's
 * mixin build it (the tide literals merged into {@code time set}) loses exactly the three tide names; vanilla's
 * {@code day}, {@code noon}, {@code night}, {@code midnight} and the time argument stay and still run.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class SiftTimeNamesGameTests {
    @GameTest(template = "weather_floor", batch = "camafy_sift_time")
    public static void theSiftsTidesLeaveTimeSetAndVanillasNamesStay(GameTestHelper h) {
        CommandDispatcher<CommandSourceStack> d = new CommandDispatcher<>();
        int[] ran = new int[1];
        var set = Commands.literal("set");
        for (String v : new String[]{"day", "noon", "night", "midnight"}) set.then(Commands.literal(v).executes(c -> ++ran[0]));
        set.then(Commands.argument("time", IntegerArgumentType.integer()).executes(c -> ++ran[0]));
        d.register(Commands.literal("time").then(set));
        // as The Sift's mixin does at the end of TimeCommand.register: a second registration merged into the first
        for (String tide : new String[]{"thrive_tide", "flow_tide", "endure_tide"}) {
            d.register(Commands.literal("time").then(Commands.literal("set").then(Commands.literal(tide).executes(c -> 0))));
        }
        List<String> removed = SiftTimeNames.strip(d);
        List<String> left = new ArrayList<>();
        CommandNode<CommandSourceStack> node = d.getRoot().getChild("time").getChild("set");
        for (CommandNode<CommandSourceStack> c : node.getChildren()) left.add(c.getName());
        int dayRan;
        try {
            d.execute("time set day", h.getLevel().getServer().createCommandSourceStack());
            d.execute("time set 6000", h.getLevel().getServer().createCommandSourceStack());
            dayRan = ran[0];
        } catch (Exception e) {
            dayRan = -1;
        }
        boolean tideParses;
        try {
            d.execute("time set endure_tide", h.getLevel().getServer().createCommandSourceStack());
            tideParses = true;
        } catch (Exception e) {
            tideParses = false;
        }
        Camafy.LOGGER.info("[sift gametest] removed {}, left {}, vanilla ran {}, endure_tide still parses {}", removed, left, dayRan, tideParses);
        if (!removed.containsAll(List.of("thrive_tide", "flow_tide", "endure_tide")) || removed.size() != 3) h.fail("removed " + removed);
        else if (!left.containsAll(List.of("day", "noon", "night", "midnight", "time")) || left.size() != 5) h.fail("left " + left);
        else if (dayRan != 2) h.fail("vanilla's /time set day and /time set 6000 ran " + dayRan + " times, not 2");
        else if (tideParses) h.fail("/time set endure_tide still runs");
        else h.succeed();
    }
}
