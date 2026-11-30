package net.camacraft.camafy.compat.thesift;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.commands.CommandSourceStack;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The Sift's tides out of {@code /time set} (0.1.138, patch {@code sift_time_names}). The Sift 2.0.2 adds
 * {@code /time set thrive_tide}, {@code flow_tide} and {@code endure_tide} to vanilla's command (its
 * {@code SiftTimeCommandMixin} registers a literal per tide when {@code TimeCommand} registers; each does something only
 * in The Sift's own dimension), so they were offered with {@code day}, {@code noon} and the rest in every world. When
 * the commands are registered (Forge's {@code RegisterCommandsEvent}, at the lowest priority, after the mixin has run;
 * again on every {@code /reload}) those literals are taken out of the {@code time set} node, which takes them out of the
 * suggestions too (a client builds its suggestions from the tree the server sends). The Sift's tides themselves, its
 * beds that only let a player sleep in the Endure Tide and its own {@code /time query day} are untouched: they read
 * the tide from its clock, never through the command. The names come from The Sift's own list of tides, so a tide a
 * later version adds goes too.
 */
public final class SiftTimeNames {
    public static final String PATCH = "sift_time_names";
    private static final String TIDES = "mielon.thesift.world.SiftTides$Tide";
    private static final List<String> KNOWN = List.of("thrive_tide", "flow_tide", "endure_tide");
    private static volatile List<String> removed = List.of();

    private SiftTimeNames() {}

    public static void init(IEventBus forge) {
        if (!Patches.isOn(PATCH) || !ModList.get().isLoaded("the_sift")) return;
        forge.addListener(EventPriority.LOWEST, (RegisterCommandsEvent e) -> strip(e.getDispatcher()));
    }

    /** Takes The Sift's tide names out of {@code /time set}; the names taken out (public for the gametest). */
    @SuppressWarnings("unchecked")
    public static List<String> strip(CommandDispatcher<CommandSourceStack> dispatcher) {
        CommandNode<CommandSourceStack> time = dispatcher.getRoot().getChild("time");
        CommandNode<CommandSourceStack> set = time == null ? null : time.getChild("set");
        if (set == null) return List.of();
        List<String> out = new ArrayList<>();
        try {
            Field children = CommandNode.class.getDeclaredField("children");
            Field literals = CommandNode.class.getDeclaredField("literals");
            children.setAccessible(true);
            literals.setAccessible(true);
            Map<String, ?> c = (Map<String, ?>) children.get(set);
            Map<String, ?> l = (Map<String, ?>) literals.get(set);
            for (String name : tideNames()) {
                boolean had = c.remove(name) != null;
                had |= l.remove(name) != null;
                if (had) out.add(name);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] sift_time_names: The Sift's tides stay in /time set ({})", e.toString());
            return List.of();
        }
        removed = List.copyOf(out);
        if (!out.isEmpty()) Camafy.LOGGER.info("[Camafy] sift_time_names: took {} out of /time set", out);
        return out;
    }

    /** {@code <tide>_tide} for each of The Sift's tides, as its mixin names them; the three of 2.0.2 when its list can't be read. */
    static Set<String> tideNames() {
        Set<String> names = new LinkedHashSet<>();
        try {
            Object[] tides = Class.forName(TIDES).getEnumConstants();
            if (tides != null) for (Object t : tides) names.add(((Enum<?>) t).name().toLowerCase(Locale.ROOT) + "_tide");
        } catch (ClassNotFoundException | LinkageError | RuntimeException e) {
            // an older or newer Sift without that enum: the names 2.0.2 uses
        }
        names.addAll(KNOWN);
        return names;
    }

    /** The names the last registration took out of {@code /time set} (tests read it). */
    public static List<String> removed() {
        return removed;
    }
}
