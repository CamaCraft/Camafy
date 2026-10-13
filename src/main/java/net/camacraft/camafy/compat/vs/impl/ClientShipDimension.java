package net.camacraft.camafy.compat.vs.impl;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.jetbrains.annotations.Nullable;
import org.valkyrienskies.mod.common.VSGameUtilsKt;

/**
 * Valkyrien Skies' id of the dimension this client is in (for {@link ResentShips}, which is loaded on both
 * sides and must not name client classes itself). Client only; VS loaded.
 *
 * @since 0.1.38
 */
public final class ClientShipDimension {
    private ClientShipDimension() {}

    /** VS's dimension id of the client's level, or null without one. */
    public static @Nullable String current() {
        ClientLevel level = Minecraft.getInstance().level;
        return level == null ? null : VSGameUtilsKt.getDimensionId(level);
    }
}
