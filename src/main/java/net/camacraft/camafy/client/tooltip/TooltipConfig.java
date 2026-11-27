package net.camacraft.camafy.client.tooltip;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.config.ConfigUtil;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraftforge.common.ForgeConfigSpec;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * The {@code [tooltips]} section of {@code camafy-client.toml} (0.1.132): whether items a server marks plain show only
 * their name and lore ({@code plainItems}), and the lines the pack maker removes from every item's tooltip
 * ({@code hideLines}). Read live.
 */
public final class TooltipConfig {
    private static ForgeConfigSpec.BooleanValue PLAIN_ITEMS;
    private static ForgeConfigSpec.ConfigValue<List<? extends String>> HIDE_LINES;

    private static List<? extends String> compiledFrom;
    private static List<LinePattern> compiled = List.of();

    private TooltipConfig() {}

    /** Defines the section on Camafy's client spec. Called once while {@code CamafyClientConfig} builds it. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Item tooltips.").push("tooltips");
        PLAIN_ITEMS = b.comment("Items a server marks plain (a hub's or a lobby's menu items) show only their name and the lines the",
                        "server wrote for them: no lines other mods add, no attributes or hints. The item id, durability and NBT",
                        "lines still show while advanced tooltips are on (F3+H). Off: they show every line as any item does.")
                .define("plainItems", true);
        HIDE_LINES = b.comment("Lines taken out of every item's tooltip, for the pack maker. Each entry is one of:",
                        "  plain text: a line that reads exactly that (formatting and the spaces around it left out, any case),",
                        "    e.g. \"Placeable\" (Supplementaries' line under books and other items it lets you place);",
                        "  key:<translation key>: a line made from that translation, in every language,",
                        "    e.g. \"key:message.supplementaries.placeable\" (the same line, whatever the player's language);",
                        "  /<regular expression>/: a line the expression is found in, e.g. \"/^Placeable( when sneaking)?$/\".",
                        "An item's name and the lore a server gave it are never taken out. Empty: nothing is.")
                .defineListAllowEmpty(List.of("hideLines"), List::of, o -> o instanceof String);
        b.pop();
    }

    /** {@code tooltips.plainItems} (default true). */
    public static boolean plainItems() {
        return PLAIN_ITEMS == null || ConfigUtil.getOr(PLAIN_ITEMS, true);
    }

    /** {@code tooltips.hideLines}, read (a pattern that can't be read is logged once and left out). */
    public static List<LinePattern> hideLines() {
        List<? extends String> now = HIDE_LINES == null ? List.of() : ConfigUtil.getOr(HIDE_LINES, List.of());
        if (now != compiledFrom && (compiledFrom == null || !compiledFrom.equals(now))) {
            List<LinePattern> out = new ArrayList<>();
            for (String raw : now) {
                LinePattern p = LinePattern.of(raw);
                if (p != null) out.add(p);
            }
            compiled = List.copyOf(out);
        }
        compiledFrom = now;
        return compiled;
    }

    /** For tests: sets {@code hideLines} (saved to the file, as an edit there would be). */
    public static void setHideLines(List<String> lines) {
        if (HIDE_LINES != null) HIDE_LINES.set(List.copyOf(lines));
    }

    /** One entry of {@code hideLines}. */
    public record LinePattern(String raw, @Nullable String text, @Nullable String key, @Nullable Pattern regex) {
        @Nullable
        static LinePattern of(@Nullable String raw) {
            if (raw == null || raw.isBlank()) return null;
            String s = raw.strip();
            if (s.startsWith("key:") && s.length() > 4) return new LinePattern(raw, null, s.substring(4).strip(), null);
            if (s.length() > 2 && s.startsWith("/") && s.endsWith("/")) {
                try {
                    return new LinePattern(raw, null, null, Pattern.compile(s.substring(1, s.length() - 1)));
                } catch (PatternSyntaxException e) {
                    LogOnce.warn(Camafy.LOGGER, "camafy:tooltips/regex/" + raw, "[Camafy] tooltips.hideLines: \"{}\" is no regular expression ({}); left out", raw, e.getDescription());
                    return null;
                }
            }
            return new LinePattern(raw, plain(s).toLowerCase(Locale.ROOT), null, null);
        }

        /** Whether the line is one this entry takes out. */
        public boolean matches(String lineText, @Nullable Component line) {
            if (key != null) return line != null && hasKey(line, key, 0);
            String plain = plain(lineText);
            if (regex != null) return regex.matcher(plain).find();
            return text != null && plain.strip().toLowerCase(Locale.ROOT).equals(text);
        }

        private static boolean hasKey(Component c, String key, int depth) {
            if (c.getContents() instanceof TranslatableContents t && t.getKey().equals(key)) return true;
            if (depth > 8) return false;
            for (Component s : c.getSiblings()) if (hasKey(s, key, depth + 1)) return true;
            return false;
        }

        private static String plain(String s) {
            String stripped = ChatFormatting.stripFormatting(s);
            return stripped == null ? "" : stripped;
        }
    }
}
