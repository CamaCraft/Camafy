package net.camacraft.camafy.client.vs;

import com.mojang.blaze3d.vertex.PoseStack;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.compat.SoftDep;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * The ghost of a ship schematic ({@code compat.vs.ShipSchematics}) where it would be pasted, drawn by VMod 1.9's own
 * schematic renderer exactly as its toolgun draws a paste (Camafy's {@code VModSchematicPreviewAtlasMixin} gives that
 * renderer its block atlas). {@link #get()} is null without VMod 1.9.x; the implementation
 * ({@code client.vs.vmod.VmodShipSchematicPreview}) is the only client class that names VMod. Since 0.1.44.
 */
public interface ShipSchematicPreview {
    /** Builds what {@link #render} draws from a schematic's bytes; null when they aren't one. Render thread. */
    @Nullable
    Object prepare(byte[] schematic);

    /** Draws the prepared vehicle with its box's centre at {@code center}, turned {@code yawRadians} as it will be placed. */
    void render(Object prepared, PoseStack pose, MultiBufferSource buffers, Vec3 camera, Vec3 center, double yawRadians);

    @Nullable
    static ShipSchematicPreview get() {
        return Holder.PREVIEW;
    }

    final class Holder {
        private Holder() {}

        static final ShipSchematicPreview PREVIEW = ModPresence.version("the_vmod").startsWith("1.9.")
                ? SoftDep.load("the_vmod", "net.camacraft.camafy.client.vs.vmod.VmodShipSchematicPreview", ShipSchematicPreview.class, null)
                : null;
    }
}
