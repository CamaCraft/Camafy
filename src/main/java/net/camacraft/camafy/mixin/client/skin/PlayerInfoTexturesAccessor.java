package net.camacraft.camafy.mixin.client.skin;

import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

/**
 * A player-list entry's skin lookup state, for {@code client.skin.SkinLookupRetries}: whether vanilla has asked for
 * the textures ({@code pendingTextures}, set once and never cleared by vanilla) and which have arrived. Since 0.1.68.
 */
@Mixin(PlayerInfo.class)
public interface PlayerInfoTexturesAccessor {
    @Accessor("pendingTextures")
    boolean camafy$pendingTextures();

    @Accessor("pendingTextures")
    void camafy$setPendingTextures(boolean pending);

    @Accessor("textureLocations")
    Map<MinecraftProfileTexture.Type, ResourceLocation> camafy$textureLocations();
}
