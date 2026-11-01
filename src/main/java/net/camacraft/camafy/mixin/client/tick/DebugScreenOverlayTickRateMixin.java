package net.camacraft.camafy.mixin.client.tick;

import net.camacraft.camafy.client.tick.ClientTickRates;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * 1.20.3's F3 server line: "Integrated server @ 3/50.0 ms ticks (frozen), ..." (the mean tick time, the target, the
 * state: frozen, frozen - stepping, sprinting) and "\"server\" server (frozen), ..." on a remote one.
 *
 * @since 0.1.57
 */
@Mixin(DebugScreenOverlay.class)
public abstract class DebugScreenOverlayTickRateMixin {
    @Shadow @Final private Minecraft minecraft;

    @Inject(method = "getGameInformation", at = @At("RETURN"), require = 0)
    private void camafy$tickState(CallbackInfoReturnable<List<String>> cir) {
        List<String> lines = cir.getReturnValue();
        if (lines == null || minecraft.level == null) return;
        String suffix = ClientTickRates.debugSuffix(minecraft);
        String target = ClientTickRates.debugTargetMillis(minecraft);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line == null) continue;
            if (line.startsWith("Integrated server @") && line.contains(" ms ticks,")) {
                lines.set(i, line.replaceFirst(" ms ticks,", "/" + target + " ms ticks" + suffix + ","));
                return;
            }
            int server = line.indexOf("\" server,");
            if (server > 0 && line.endsWith(" rx")) {
                lines.set(i, line.substring(0, server) + "\" server" + suffix + line.substring(server + "\" server".length()));
                return;
            }
        }
    }
}
