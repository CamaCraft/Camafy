package net.camacraft.camafy.mixin.client.skin;

import com.mojang.authlib.properties.PropertyMap;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The client's own profile properties (its skin and cape, as Mojang answered), which vanilla fills once through
 * authlib's cached lookup and then keeps; {@code client.skin.SkinLookupRetries} puts a later answer in. Since 0.1.68.
 */
@Mixin(Minecraft.class)
public interface MinecraftProfilePropertiesAccessor {
    @Accessor("profileProperties")
    PropertyMap camafy$profileProperties();
}
