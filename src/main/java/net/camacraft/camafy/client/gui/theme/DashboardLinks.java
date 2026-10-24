package net.camacraft.camafy.client.gui.theme;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * The pack's dashboards, linked to each other without depending on each other: a mod with a menu registers a link here
 * (Valkyrien Garages' garage), and a dashboard shows every registered link as a tab of its own (CamaCraft Frontiers'
 * faction dashboard) that opens that menu with the dashboard as the screen it returns to. Client only. Since 0.1.44.
 */
public final class DashboardLinks {
    /** A menu: its tab title, how to open it (given the screen to go back to), and where it sorts. */
    public record Link(ResourceLocation id, Component title, Consumer<Screen> open, int order) {}

    private static final Map<ResourceLocation, Link> LINKS = new ConcurrentHashMap<>();

    private DashboardLinks() {}

    /** Registers (or replaces) a menu. {@code open} gets the dashboard the link was clicked in. */
    public static void register(ResourceLocation id, Component title, int order, Consumer<Screen> open) {
        LINKS.put(id, new Link(Objects.requireNonNull(id), Objects.requireNonNull(title), Objects.requireNonNull(open), order));
    }

    public static void unregister(ResourceLocation id) {
        LINKS.remove(id);
    }

    /** Every registered menu but {@code except} (the dashboard asking), by order then id. */
    public static List<Link> all(@Nullable ResourceLocation except) {
        List<Link> out = new ArrayList<>();
        for (Link link : LINKS.values()) if (!link.id().equals(except)) out.add(link);
        out.sort(Comparator.comparingInt(Link::order).thenComparing(l -> l.id().toString()));
        return out;
    }
}
