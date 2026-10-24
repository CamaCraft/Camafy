package net.camacraft.camafy.client.stellarview;

import net.camacraft.camafy.client.CamafyClientConfig;
import net.camacraft.camafy.world.Dimensions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * Stellar View's sky for a world without one of its own ({@code stellarView.viewCenterByKind} in camafy-client.toml).
 *
 * <p><b>Why:</b> Stellar View draws its stars and galaxy from a "view center" named after the dimension (a resource
 * pack's {@code assets/<namespace>/stellarview/view_centers/<path>.json}) and ships them for the overworld, the End, the
 * Aether and the Twilight Forest. A world made while the server ran (Multiworld's {@code camacraft:test}, 2026-10-23) has
 * none: its sky had no Stellar View stars at all, on its own or under VS Genesis' sky (Space Events draws Stellar View's
 * deep sky behind Genesis' bodies only where a view center exists).
 *
 * <p><b>How:</b> Stellar View looks every view center up by id ({@code ViewCenters}: present, get, draw); for the id of
 * the world this client is in, when Stellar View has none, the lookup is answered with the view center of the world's
 * kind ({@link Dimensions#kind}: an overworld-type world the overworld's, an End-type world the End's; mixin
 * {@code mixin.client.stellarview.ViewCentersByKindMixin}, applied only with Stellar View 0.x). Ids of other worlds and
 * worlds of other kinds are left as they are, and a resource pack's own view center for the world wins. Since 0.1.47.
 */
public final class StellarViewSkies {
    private static final ResourceLocation OVERWORLD = Level.OVERWORLD.location();
    private static final ResourceLocation END = Level.END.location();

    private StellarViewSkies() {}

    /** The view center Stellar View should use for {@code id}, given whether it has one of that name. */
    public static ResourceLocation viewCenterFor(ResourceLocation id, boolean present) {
        if (present || id == null || !CamafyClientConfig.stellarViewViewCenterByKind()) return id;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(id)) return id;
        return switch (Dimensions.kind(level)) {
            case OVERWORLD -> OVERWORLD;
            case END -> END;
            default -> id;
        };
    }
}
