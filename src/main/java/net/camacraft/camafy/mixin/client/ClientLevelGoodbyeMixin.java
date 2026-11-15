package net.camacraft.camafy.mixin.client;

import net.camacraft.camafy.network.Disconnects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The client's goodbye ({@link Disconnects}, 0.1.97): the game leaves a world by its own choice through
 * {@code ClientLevel.disconnect} (the pause menu's button, closing the game), and Camafy tells the server first, so the
 * server can tell a player who quit from one whose connection was lost or whose game crashed. A plain injection at the
 * head; the message goes out before the connection is closed behind it.
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelGoodbyeMixin {

    @Inject(method = "disconnect()V", at = @At("HEAD"))
    private void camafy$sayGoodbye(CallbackInfo ci) {
        ClientPacketListener listener = Minecraft.getInstance().getConnection();
        if (listener != null) Disconnects.sayGoodbye(listener.getConnection());
    }
}
