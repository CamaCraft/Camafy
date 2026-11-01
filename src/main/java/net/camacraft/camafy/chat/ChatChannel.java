package net.camacraft.camafy.chat;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Where a player's chat message goes with Camafy's local chat ({@code [chat] localChat}). Since 0.1.65.
 *
 * <ul>
 *   <li>{@link #TALK}: players within {@code talkRange} (64) blocks, in the same world.</li>
 *   <li>{@link #SHOUT}: players within {@code shoutRange} (192) blocks, at most once every {@code shoutCooldownSeconds}.</li>
 *   <li>{@link #FACTION}: the online members of the sender's faction ({@code team.Teams}, kind FACTION), anywhere.</li>
 *   <li>{@link #TEAM}: the sender's team in a running team match, else their lobby party, anywhere.</li>
 *   <li>{@link #SPECTATORS}: a running match's eliminated players and spectators; never picked, a spectator's chat
 *       always goes here, and only to them.</li>
 * </ul>
 */
public enum ChatChannel {
    TALK("Talk", ChatFormatting.GRAY),
    SHOUT("Shout", ChatFormatting.GOLD),
    FACTION("Faction", ChatFormatting.GREEN),
    TEAM("Team", ChatFormatting.AQUA),
    SPECTATORS("Spec", ChatFormatting.DARK_GRAY);

    private final String label;
    private final ChatFormatting colour;

    ChatChannel(String label, ChatFormatting colour) {
        this.label = label;
        this.colour = colour;
    }

    /** The channel's name as typed in {@code /ch <name>}. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The English name shown in the tag, also the fallback of the translation {@code camafy.chat.channel.<id>}. */
    public String label() {
        return label;
    }

    public ChatFormatting colour() {
        return colour;
    }

    /** The channel's name for messages to the player (translated on clients with Camafy, English on others). */
    public MutableComponent displayName() {
        return Component.translatableWithFallback("camafy.chat.channel." + id(), label).withStyle(colour);
    }

    /** Whether a player may pick this channel with {@code /ch} (a spectator's channel is never picked). */
    public boolean pickable() {
        return this != SPECTATORS;
    }

    /** The next pickable channel after this one, for the client key and {@code /ch cycle}. */
    public ChatChannel next() {
        ChatChannel[] all = values();
        for (int i = 1; i <= all.length; i++) {
            ChatChannel c = all[(ordinal() + i) % all.length];
            if (c.pickable()) return c;
        }
        return TALK;
    }

    @Nullable
    public static ChatChannel byId(String id) {
        if (id == null) return null;
        for (ChatChannel c : values()) if (c.id().equalsIgnoreCase(id)) return c;
        return null;
    }
}
