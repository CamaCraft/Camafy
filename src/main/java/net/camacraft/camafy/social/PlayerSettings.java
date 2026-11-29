package net.camacraft.camafy.social;

import net.camacraft.camafy.Camafy;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * A player's own settings that several mods keep (0.1.134), gathered in one list so one screen can show them all:
 * each mod registers the settings it keeps (CamaCraft Social: friend notices, join requests, chat channels; Game
 * Start: hiding other players in a hub), and the settings screen (CamaCraft Social's {@code /settings}) lists those
 * {@link #shownTo} a player, grouped by {@link Setting#group}, and sets them. A setting is a pick from two or more
 * options; one with {@code Off} and {@code On} is a switch ({@link #toggle}).
 * <pre>{@code
 * PlayerSettings.register(PlayerSettings.toggle(id("friend_notices"), "Friends", "Friend notices",
 *         "Tell me when a friend joins or leaves the network", p -> true, p -> notices(p), (p, on) -> setNotices(p, on)));
 * }</pre>
 * The mod that keeps a setting saves it; nothing here is saved. Server thread.
 */
public final class PlayerSettings {
    /**
     * One setting: its id, the group it is listed under, its label and description, its options (two or more labels),
     * whether a player is shown it, the option a player has (an index into {@code options}) and how to set it. {@code
     * order} sorts it within its group (lower first, then the label).
     */
    public record Setting(ResourceLocation id, String group, String label, String description, List<String> options, int order,
                          Predicate<ServerPlayer> shown, ToIntFunction<ServerPlayer> get, BiConsumer<ServerPlayer, Integer> set) {
        public Setting {
            if (id == null || options == null || options.size() < 2 || shown == null || get == null || set == null) {
                throw new IllegalArgumentException("a setting needs an id, two or more options and its three functions");
            }
            group = group == null ? "" : group;
            label = label == null ? id.toString() : label;
            description = description == null ? "" : description;
            options = List.copyOf(options);
        }

        /** Whether it is an Off/On switch. */
        public boolean isToggle() {
            return options.size() == 2 && "Off".equals(options.get(0)) && "On".equals(options.get(1));
        }

        /** The option the player has, held inside the options (a getter that fails or strays answers the first). */
        public int valueOf(ServerPlayer player) {
            try {
                int v = get.applyAsInt(player);
                return v < 0 || v >= options.size() ? 0 : v;
            } catch (RuntimeException e) {
                Camafy.LOGGER.warn("[Camafy] settings: {} failed to read for {}", id, player.getGameProfile().getName(), e);
                return 0;
            }
        }

        /** Sets the option {@code value} (held inside the options); false when the setting refused or failed. */
        public boolean apply(ServerPlayer player, int value) {
            if (value < 0 || value >= options.size() || !shown.test(player)) return false;
            try {
                set.accept(player, value);
                return true;
            } catch (RuntimeException e) {
                Camafy.LOGGER.warn("[Camafy] settings: {} failed to set for {}", id, player.getGameProfile().getName(), e);
                return false;
            }
        }
    }

    private static final Map<ResourceLocation, Setting> SETTINGS = new ConcurrentHashMap<>();

    private PlayerSettings() {}

    /** An Off/On switch. */
    public static Setting toggle(ResourceLocation id, String group, String label, String description, int order,
                                 Predicate<ServerPlayer> shown, Predicate<ServerPlayer> on, BiConsumer<ServerPlayer, Boolean> set) {
        return new Setting(id, group, label, description, List.of("Off", "On"), order, shown,
                p -> on.test(p) ? 1 : 0, (p, v) -> set.accept(p, v == 1));
    }

    /** Registers a setting (a later one with the same id replaces it). At mod construction or server start. */
    public static void register(Setting setting) {
        if (setting == null) return;
        Setting before = SETTINGS.put(setting.id(), setting);
        if (before != null && before != setting) Camafy.LOGGER.debug("[Camafy] settings: {} registered again", setting.id());
    }

    /** Takes a setting out of the list. */
    public static void unregister(ResourceLocation id) {
        if (id != null) SETTINGS.remove(id);
    }

    /** Every registered setting, by group, then order, then label. */
    public static List<Setting> all() {
        List<Setting> list = new ArrayList<>(SETTINGS.values());
        list.sort(ORDER);
        return list;
    }

    /** The settings {@code player} is shown, by group, then order, then label (a {@code shown} that fails hides it). */
    public static List<Setting> shownTo(ServerPlayer player) {
        List<Setting> list = new ArrayList<>();
        for (Setting s : SETTINGS.values()) {
            try {
                if (s.shown().test(player)) list.add(s);
            } catch (RuntimeException e) {
                Camafy.LOGGER.warn("[Camafy] settings: {} failed to say whether it is shown", s.id(), e);
            }
        }
        list.sort(ORDER);
        return list;
    }

    /** The setting with this id, or null. */
    public static Setting get(ResourceLocation id) {
        return id == null ? null : SETTINGS.get(id);
    }

    private static final Comparator<Setting> ORDER = Comparator.comparing(Setting::group)
            .thenComparingInt(Setting::order).thenComparing(Setting::label);
}
