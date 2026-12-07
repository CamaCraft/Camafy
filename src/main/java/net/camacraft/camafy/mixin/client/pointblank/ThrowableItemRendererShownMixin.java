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
 * Point Blank's grenades and other thrown items drawn where no player holds them (0.1.143, patch {@code pointblank_shown_guns},
 * switch {@code -Dcamafy.pointBlankShownGuns=false}): its throwable renderer asks for a player the way its gun renderer does
 * ({@link GunItemRendererShownMixin}), and where it finds none this client's player is taken. Plain Mixin, by name, client
 * only, Point Blank 2.2 only.
 */
@Pseudo
@Mixin(targets = "com.vicmatskiv.pointblank.client.render.ThrowableItemRenderer", remap = false)
public abstract class ThrowableItemRendererShownMixin {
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
