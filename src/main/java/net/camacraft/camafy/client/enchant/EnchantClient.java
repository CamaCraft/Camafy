package net.camacraft.camafy.client.enchant;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.bans.ItemBans;
import net.camacraft.camafy.client.bans.BansClient;
import net.camacraft.camafy.enchant.EnchantControl;
import net.camacraft.camafy.enchant.EnchantRules;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * The client half of enchantment control: the rules a server sends ({@code camafy:enchantments}) kept as this
 * client's copy (an anvil's preview is worked out on both sides), then the creative tabs filtered again and JEI's list
 * refreshed, so books of enchantments the rules take out leave both. A single-player client shares its server's rules.
 *
 * @since 0.1.109
 */
public final class EnchantClient {
    private EnchantClient() {
    }

    public static void init(IEventBus forge) {
        forge.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            // a session that had a player and wasn't single player hands its copy back (the bans' rule, 0.1.106)
            if (e.getPlayer() != null && !Minecraft.getInstance().hasSingleplayerServer()) EnchantControl.setFromServer(EnchantRules.EMPTY);
        });
    }

    public static void onRules(String json) {
        EnchantRules rules;
        try {
            rules = EnchantRules.fromJsonText(json);
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] enchantments: the rules from the server couldn't be read: {}", e.toString());
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!mc.hasSingleplayerServer()) EnchantControl.setFromServer(rules);
        net.camacraft.camafy.client.compat.jei.start.ServerRules.enchantmentsArrived(); // JEI's start waits for them (0.1.165)
        BansClient.rebuildTabs(mc);
        if (BansClient.hasJei()) net.camacraft.camafy.client.compat.jei.JeiBans.apply(ItemBans.current());
    }
}
