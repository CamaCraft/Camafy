package net.camacraft.camafy.client.vs.instancing;

import dev.engine_room.flywheel.api.instance.InstanceHandle;
import dev.engine_room.flywheel.api.instance.InstanceType;
import dev.engine_room.flywheel.api.layout.FloatRepr;
import dev.engine_room.flywheel.api.layout.IntegerRepr;
import dev.engine_room.flywheel.api.layout.Layout;
import dev.engine_room.flywheel.api.layout.LayoutBuilder;
import dev.engine_room.flywheel.lib.instance.AbstractInstance;
import dev.engine_room.flywheel.lib.instance.SimpleInstanceType;
import dev.engine_room.flywheel.lib.util.ExtraMemoryOps;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

/**
 * One ship of an instanced family as Flywheel draws it: its ship-to-world matrix (relative to Flywheel's render origin)
 * and the lowest corner of its box in the shipyard, as integers. The corner is what lets the fragment shader
 * ({@code camafy:light/shipyard.glsl}) read the ship's own light, the light of its shipyard cells, to the block: a
 * shipyard position is tens of millions of blocks out and doesn't fit a float.
 *
 * <p>Three instance types with the same layout: {@link #PLAIN}; {@link #COLORFUL} for a Flywheel whose shaders are
 * Colorful Lighting's (its vertex stage declares a per-vertex colored light every instance shader has to write, read
 * there from the ship's shipyard cells too; see {@code instance/ship_colorful.vert}); and {@link #COLORFUL_WHITE},
 * which writes "no colored light" there. {@code FlywheelShips} picks one when its visual is made.
 */
final class ShipInstance extends AbstractInstance {
    private static final Layout LAYOUT = LayoutBuilder.create()
            .matrix("pose", FloatRepr.FLOAT, 4)
            .vector("corner", IntegerRepr.INT, 3)
            .build();
    private static final long CORNER_OFFSET = LAYOUT.asMap().get("corner").byteOffset();
    private static final long POSE_OFFSET = LAYOUT.asMap().get("pose").byteOffset();

    static final InstanceType<ShipInstance> PLAIN = type("instance/ship.vert");
    static final InstanceType<ShipInstance> COLORFUL = type("instance/ship_colorful.vert");
    static final InstanceType<ShipInstance> COLORFUL_WHITE = type("instance/ship_colorful_white.vert");

    final Matrix4f pose = new Matrix4f();
    int cornerX, cornerY, cornerZ;

    private ShipInstance(InstanceType<? extends ShipInstance> type, InstanceHandle handle) {
        super(type, handle);
    }

    private static InstanceType<ShipInstance> type(String vertexShader) {
        return SimpleInstanceType.<ShipInstance>builder(ShipInstance::new)
                .layout(LAYOUT)
                .writer((ptr, instance) -> {
                    ExtraMemoryOps.putMatrix4f(ptr + POSE_OFFSET, instance.pose);
                    MemoryUtil.memPutInt(ptr + CORNER_OFFSET, instance.cornerX);
                    MemoryUtil.memPutInt(ptr + CORNER_OFFSET + 4, instance.cornerY);
                    MemoryUtil.memPutInt(ptr + CORNER_OFFSET + 8, instance.cornerZ);
                })
                .vertexShader(new ResourceLocation("camafy", vertexShader))
                .cullShader(new ResourceLocation("camafy", "instance/cull/ship.glsl"))
                .build();
    }
}
