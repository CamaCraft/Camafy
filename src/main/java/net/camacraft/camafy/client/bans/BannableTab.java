package net.camacraft.camafy.client.bans;

/**
 * What {@code mixin.client.bans.CreativeModeTabBansMixin} adds to every creative tab: filter the contents the tab last
 * built against the ban list in force. True when the tab's shown contents changed.
 *
 * @since 0.1.70
 */
public interface BannableTab {
    boolean camafy$refilter();
}
