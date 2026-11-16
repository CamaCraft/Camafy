package net.camacraft.camafy.client.chat;

import com.mojang.blaze3d.platform.InputConstants;
import net.camacraft.camafy.client.input.Keys;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * Local chat's client convenience (0.1.65): a key (unbound by default, under Multiplayer) that moves the player's chat
 * channel to the next one they can use, by sending the server's own {@code /ch cycle}; the server answers above the
 * hotbar. No network channel: it does exactly what typing the command does, and nothing on a server without Camafy's
 * local chat (the command isn't there). Polled once a client tick; queued presses made in a screen are dropped.
 */
public final class ChatChannelKey {
    public static final KeyMapping CYCLE = new KeyMapping("key.camafy.chat_channel", KeyConflictContext.IN_GAME,
            InputConstants.UNKNOWN, "key.categories.multiplayer");

    private ChatChannelKey() {}

    public static void init(IEventBus forge, IEventBus mod) {
        if (!net.camacraft.camafy.patch.Patches.isOn("local_chat")) return; // 0.1.110: no channel key unless local chat is on
        mod.addListener((RegisterKeyMappingsEvent e) -> e.register(CYCLE));
        forge.addListener((TickEvent.ClientTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END) tick();
        });
    }

    private static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || !Keys.safeIsActive(CYCLE)) {
            Keys.drainClicks(CYCLE);
            return;
        }
        if (Keys.drainClicks(CYCLE) == 0) return;
        var connection = mc.player.connection;
        if (connection.getCommands().getRoot().getChild("ch") == null) return;
        connection.sendCommand("ch cycle");
    }
}
