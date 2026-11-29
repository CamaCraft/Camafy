package net.camacraft.camafy.compat.zpl;

import com.bawnorton.mixinsquared.api.MixinCanceller;
import net.camacraft.camafy.patch.Patches;

import java.util.List;

/**
 * Zero Point Labs 1.5.0's {@code PonderLevelMixin} is a common mixin into Create's {@code PonderLevel} whose handler
 * takes a {@code PoseStack}, a class only the client has. On a dedicated server the first class to touch
 * {@code PonderLevel} fails to load ({@code ClassMetadataNotFoundException: com.mojang.blaze3d.vertex.PoseStack}):
 * Clockwork's heat network asks {@code level instanceof PonderLevel} from every gas thruster, duct and other heat node's
 * tick, so each of them threw a {@code MixinTransformerError} and was stopped by Neruina. Ponder scenes are drawn
 * only on the client, so on a dedicated server the mixin is left out (patch {@code zpl_server_ponder}).
 */
public final class ZplServerPonderCanceller implements MixinCanceller {
    private static final String MIXIN = "g_mungus.zpl.mixin.PonderLevelMixin";

    @Override
    public boolean shouldCancel(List<String> targetClassNames, String mixinClassName) {
        if (!MIXIN.equals(mixinClassName)) return false;
        if (!net.minecraftforge.fml.loading.FMLLoader.getDist().isDedicatedServer()) return false;
        return Patches.isOn("zpl_server_ponder");
    }
}
