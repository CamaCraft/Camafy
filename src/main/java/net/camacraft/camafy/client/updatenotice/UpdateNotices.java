package net.camacraft.camafy.client.updatenotice;

import net.camacraft.camafy.config.ConfigUtil;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraftforge.common.ForgeConfigSpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Other mods' update notices kept out of the chat (0.1.152, patch {@code update_notices_hidden}): a line a mod adds to the
 * chat to say a newer version of it is out is dropped as it arrives, before the chat keeps, logs or narrates it. A line is
 * known by a translation key anywhere in it ({@code [updateNotices] hiddenKeys} of {@code camafy-client.toml}: the key
 * itself, its arguments and its siblings are looked through) or by a piece of its text ({@code hiddenTexts}, compared
 * without case: for mods that send plain text). Each dropped line is written to the log once as it is dropped. The mods'
 * own switches (where they have one) stay the first way to silence them; this is for the rest. Mixin
 * {@code client.updatenotice.ChatComponentUpdateNoticeMixin}; {@code -Dcamafy.hideUpdateNotices=false} lets every line
 * through while the game runs.
 */
public final class UpdateNotices {
    public static final String PATCH = "update_notices_hidden";
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");

    /** The keys of the update lines of the pack's mods that have no switch, or a switch that still shows a line once. */
    private static final List<String> DEFAULT_KEYS = List.of(
            "message.the_sift.update_available", "message.the_sift.update_download", // The Sift: no switch (a JVM property only)
            "vivecraft.messages.updateAvailable", // Vivecraft: "Update Message" is Always or Once, never off
            "majruszlibrary.update_available", "majruszlibrary.update_versions", // Majrusz's library (send_new_available_updates_message)
            "messages.securitycraft:tip.outdated"); // SecurityCraft's join tip (sayThanksMessage)
    /** Plain-text update lines (pieces, compared without case). */
    private static final List<String> DEFAULT_TEXTS = List.of(
            "has a new version!", // Chunks Fade In's notifier (update-notifier-enabled), plain text
            "[The Sift] Version", // The Sift's line where its language file is missing
            "[Vivecraft] Update available"); // Vivecraft's line where its language file is missing

    private static ForgeConfigSpec.ConfigValue<List<? extends String>> HIDDEN_KEYS;
    private static ForgeConfigSpec.ConfigValue<List<? extends String>> HIDDEN_TEXTS;

    private static List<? extends String> keysFrom, textsFrom;
    private static Set<String> keys = Set.copyOf(DEFAULT_KEYS);
    private static List<String> texts = lower(DEFAULT_TEXTS);
    private static int hidden;

    private UpdateNotices() {}

    /** Defines the section on Camafy's client spec. Called once while {@code CamafyClientConfig} builds it. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Other mods' update notices kept out of the chat (patch update_notices_hidden).").push("updateNotices");
        HIDDEN_KEYS = b.comment("Translation keys of chat lines to drop: a line holding one of these keys anywhere (in itself, its",
                        "arguments or the parts after it) never reaches the chat. Add a mod's key to silence its update line.")
                .defineListAllowEmpty("hiddenKeys", DEFAULT_KEYS, o -> o instanceof String s && !s.isBlank());
        HIDDEN_TEXTS = b.comment("Pieces of text of chat lines to drop, compared without case: for mods that send their update line",
                        "as plain text. Keep them specific: a piece common in ordinary chat would hide that chat too.")
                .defineListAllowEmpty("hiddenTexts", DEFAULT_TEXTS, o -> o instanceof String s && !s.isBlank());
        b.pop();
    }

    /**
     * Whether {@code message} is an update notice to keep out of the chat. Called once per line added to the chat, never
     * per frame; nothing is looked at with the patch off or both lists empty.
     */
    public static boolean hide(Component message) {
        if (message == null || !Patches.isOn(PATCH) || "false".equals(System.getProperty("camafy.hideUpdateNotices"))) return false;
        refresh();
        if (keys.isEmpty() && texts.isEmpty()) return false;
        boolean drop = !keys.isEmpty() && holdsKey(message, 0);
        if (!drop && !texts.isEmpty()) {
            String text = message.getString().toLowerCase(Locale.ROOT);
            for (String t : texts) {
                if (text.contains(t)) {
                    drop = true;
                    break;
                }
            }
        }
        if (drop) {
            hidden++;
            String shown = message.getString();
            LOGGER.info("[Camafy] kept an update notice out of the chat: {}", shown.length() > 300 ? shown.substring(0, 300) + "..." : shown);
        }
        return drop;
    }

    /** How many lines were kept out of the chat in this run (for the pack harness). */
    public static int hiddenCount() {
        return hidden;
    }

    private static boolean holdsKey(Component c, int depth) {
        if (depth > 8) return false;
        if (c.getContents() instanceof TranslatableContents t) {
            if (keys.contains(t.getKey())) return true;
            for (Object arg : t.getArgs()) {
                if (arg instanceof Component a && holdsKey(a, depth + 1)) return true;
            }
        }
        for (Component sibling : c.getSiblings()) {
            if (holdsKey(sibling, depth + 1)) return true;
        }
        return false;
    }

    /** The lists as the config holds them now (built again only when the config hands out a new list). */
    private static void refresh() {
        if (HIDDEN_KEYS == null) return; // the defaults until the client config is built; getOr answers them until it is loaded
        List<? extends String> k = ConfigUtil.getOr(HIDDEN_KEYS, DEFAULT_KEYS);
        if (k != keysFrom) {
            keysFrom = k;
            Set<String> set = new HashSet<>();
            for (String s : k) set.add(s.trim());
            keys = set;
        }
        List<? extends String> t = ConfigUtil.getOr(HIDDEN_TEXTS, DEFAULT_TEXTS);
        if (t != textsFrom) {
            textsFrom = t;
            texts = lower(t);
        }
    }

    private static List<String> lower(List<? extends String> in) {
        List<String> out = new ArrayList<>(in.size());
        for (String s : in) if (!s.isBlank()) out.add(s.trim().toLowerCase(Locale.ROOT));
        return out;
    }
}
