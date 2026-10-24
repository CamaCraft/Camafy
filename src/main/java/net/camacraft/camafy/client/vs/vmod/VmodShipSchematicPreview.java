package net.camacraft.camafy.client.vs.vmod;

import com.mojang.blaze3d.vertex.PoseStack;
import net.camacraft.camafy.client.vs.ShipSchematicPreview;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.Vec3;
import net.spaceeye.valkyrien_ship_schematics.ShipSchematic;
import net.spaceeye.valkyrien_ship_schematics.interfaces.IShipSchematic;
import net.spaceeye.vmod.rendering.types.special.SchematicRenderer;
import net.spaceeye.vmod.utils.GetQuatFromDirKt;
import org.jetbrains.annotations.Nullable;
import org.joml.AxisAngle4d;
import org.joml.Quaterniond;
import org.joml.Quaternionf;

/**
 * VMod 1.9's own schematic renderer for {@link ShipSchematicPreview}: half transparent, block entities drawn, placed
 * and turned as {@code SchemRenderer.renderBlocks} places a toolgun paste (the box's centre at the point, the turn about
 * the vertical times VMod's rotation for an upward face). Loaded by name through {@link ShipSchematicPreview} with VMod 1.9.x.
 */
public final class VmodShipSchematicPreview implements ShipSchematicPreview {
    private static final float TRANSPARENCY = 0.5F;

    @Override
    @Nullable
    public Object prepare(byte[] schematic) {
        IShipSchematic schem = ShipSchematic.getSchematicFromBytes(schematic);
        return schem == null || schem.getInfo() == null ? null : new SchematicRenderer(schem, TRANSPARENCY, true);
    }

    @Override
    public void render(Object prepared, PoseStack pose, MultiBufferSource buffers, Vec3 camera, Vec3 center, double yawRadians) {
        Quaterniond fromUp = GetQuatFromDirKt.getQuatFromDir(new net.spaceeye.vmod.utils.Vector3d(0, 1, 0));
        Quaterniond rotation = new Quaterniond().mul(new Quaterniond(new AxisAngle4d(yawRadians, 0, 1, 0))).mul(fromUp).normalize();
        pose.pushPose();
        pose.translate(center.x - camera.x, center.y - camera.y, center.z - camera.z);
        pose.mulPose(rotation.get(new Quaternionf()));
        ((SchematicRenderer) prepared).render(buffers, pose);
        pose.popPose();
    }
}
