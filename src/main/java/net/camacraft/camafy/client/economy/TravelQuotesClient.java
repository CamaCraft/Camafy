package net.camacraft.camafy.client.economy;

import net.camacraft.camafy.economy.travel.TravelQuotes;
import net.minecraft.client.Minecraft;

import javax.annotation.Nullable;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.UUID;

/**
 * The client's half of {@link TravelQuotes} (0.1.107): the prices the server sent for the travel menu that is open.
 * They count only while that menu (by its container id) is the one the player has open, so a menu opened later never
 * shows an older menu's prices. Render thread.
 */
public final class TravelQuotesClient {
    @Nullable
    private static volatile TravelQuotes.Quotes latest;

    private TravelQuotesClient() {}

    public static void accept(TravelQuotes.Quotes quotes) {
        latest = quotes;
    }

    /** The prices of the menu the player has open, or null when the server sent none for it. */
    @Nullable
    public static TravelQuotes.Quotes forOpenMenu() {
        TravelQuotes.Quotes q = latest;
        Minecraft mc = Minecraft.getInstance();
        if (q == null || mc.player == null || mc.player.containerMenu == null) return null;
        return mc.player.containerMenu.containerId == q.containerId() ? q : null;
    }

    /** What travelling to {@code destination} from the open menu costs, if the server priced it. */
    public static OptionalLong price(@Nullable UUID destination) {
        TravelQuotes.Quotes q = forOpenMenu();
        if (q == null || destination == null) return OptionalLong.empty();
        Long p = q.prices().get(destination);
        return p == null ? OptionalLong.empty() : OptionalLong.of(p);
    }

    /** A price short enough to sit on a 16-pixel icon: 32, 950, 1.2k, 15k, 2.5M. */
    public static String compact(long amount) {
        if (amount < 1000) return Long.toString(amount);
        if (amount < 10_000) return trim(String.format(Locale.ROOT, "%.1fk", amount / 1000.0));
        if (amount < 1_000_000) return (amount / 1000) + "k";
        if (amount < 10_000_000) return trim(String.format(Locale.ROOT, "%.1fM", amount / 1_000_000.0));
        return (amount / 1_000_000) + "M";
    }

    private static String trim(String s) {
        return s.replace(".0k", "k").replace(".0M", "M");
    }
}
