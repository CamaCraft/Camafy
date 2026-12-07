package net.camacraft.camafy.mixin.client.pointblank;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Point Blank's guns drawn where no player holds them (0.1.143, patch {@code pointblank_shown_guns}; switch
 * {@code -Dcamafy.pointBlankShownGuns=false}). Point Blank 2.2's gun renderer draws a gun only for a player: in first
 * person and on the ground (a dropped gun) it takes this client's player, everywhere else the living entity drawn last
 * ({@code ClientEventHandler.getCurrentEntityLiving}, which is never cleared: its post-render handler isn't registered), and
 * when that is no player it draws nothing. So a gun on a pedestal (Supplementaries', Iron's Spells', Vanilla Tweaks'), in an
 * item frame, on an armor stand or in a mob's or NPC's hand was invisible, unless the last body drawn happened to be a player;
 * breaking the pedestal still dropped it. Where Point Blank finds no player, this client's player is taken, as Point Blank
 * itself does for a gun on the ground: the gun is drawn in its resting pose with its attachments. Plain Mixin, by name
 * ({@code @Pseudo}), client only, applied only with Point Blank 2.2 ({@code CamafyMixinPlugin}); a later version is left as it is.
 */
@Pseudo
@Mixin(targets = "com.vicmatskiv.pointblank.client.render.GunItemRenderer", remap = false)
public abstract class GunItemRendererShownMixin {
    @Inject(method = "getPlayer(Lnet/minecraft/world/item/ItemDisplayContext;)Lnet/minecraft/world/entity/player/Player;",
            at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private void camafy$anyPlayer(ItemDisplayContext context, CallbackInfoReturnable<Player> cir) {
        // the switch is read here too, so a running game can compare (one property look-up a draw of a gun no player holds)
        if (cir.getReturnValue() == null && !"false".equals(System.getProperty("camafy.pointBlankShownGuns"))) {
            Player local = Minecraft.getInstance().player;
            if (local != null) cir.setReturnValue(local);
        }
    }
}
