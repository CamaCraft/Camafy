package net.camacraft.camafy.mixin.client.npc;

import net.camacraft.camafy.client.gui.TabListRule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla's tab-list rule in single player ({@link TabListRule}): where vanilla keeps the list shut and Forge would open it,
 * the list is set hidden and Forge's method is skipped (only then; an injection, so other mods' hooks there stack). Not
 * required. Since 0.1.66.
 */
@Mixin(value = ForgeGui.class, remap = false)
public abstract class ForgeGuiTabListMixin {
    @Inject(method = "renderPlayerList", at = @At("HEAD"), cancellable = true, require = 0)
    private void camafy$listedPlayersOnly(int width, int height, GuiGraphics graphics, CallbackInfo ci) {
        if (!TabListRule.keepsShut()) return;
        Minecraft.getInstance().gui.getTabList().setVisible(false);
        ci.cancel();
    }
}
