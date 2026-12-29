package net.camacraft.camafy.client.vs.instancing;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.engine_room.flywheel.api.material.CardinalLightingMode;
import dev.engine_room.flywheel.api.material.LightShader;
import dev.engine_room.flywheel.api.material.Material;
import dev.engine_room.flywheel.api.material.Transparency;
import dev.engine_room.flywheel.api.model.Model;
import dev.engine_room.flywheel.lib.material.SimpleLightShader;
import dev.engine_room.flywheel.lib.material.SimpleMaterial;
import dev.engine_room.flywheel.lib.memory.MemoryBlock;
import dev.engine_room.flywheel.lib.model.ModelUtil;
import dev.engine_room.flywheel.lib.model.SimpleModel;
import dev.engine_room.flywheel.lib.model.SimpleQuadMesh;
import dev.engine_room.flywheel.lib.model.baked.VirtualBlockGetter;
import dev.engine_room.flywheel.lib.vertex.NoOverlayVertexView;
import dev.engine_room.flywheel.lib.vertex.VertexView;
import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions;
import net.minecraftforge.client.model.data.ModelData;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bakes a family's Flywheel model from its {@link ShipContent}: every block over a virtual level that holds just the ship
 * (so faces between its blocks are culled and vanilla's ambient occlusion sees its own blocks), at positions relative to
 * the lowest corner of the ship's box, through vanilla's block and liquid renderers as Flywheel's own multi-block model
 * builder does. Liquids and translucent blocks are in it; blocks that aren't drawn from a block model (chests, signs,
 * banners...) are not, they keep their own renderers.
 *
 * <p><b>Light.</b> The meshes' materials are Flywheel's chunk materials with the light shader swapped for
 * {@code camafy:light/shipyard*.glsl}: each fragment reads its own ship's light in the shipyard (see {@link ShipInstance}).
 * The vertices carry the light of the ship's own light sources (a flood fill through the ship's air, as vanilla's block
 * light spreads) and no sky light; the shader takes the larger of that and what it reads.
 *
 * <p><b>Shading</b> (0.1.36) is baked as Valkyrien Skies' own draw bakes it: vanilla's directional shade of each face in
 * the ship's own frame (up 1.0, down 0.5, north and south 0.8, east and west 0.6, from the level) and vanilla's ambient
 * occlusion from the ship's own blocks, both in the vertex colours; the materials have Flywheel's directional shading
 * off and the light shader adds no ambient occlusion of its own. (0.1.31 to 0.1.35 shaded each face by its direction in
 * the WORLD and darkened corners twice: a turned or tumbling ship's faces came out much darker than Valkyrien Skies
 * draws them.)
 *
 * <p><b>Translucency</b> (0.1.36). The translucent and tripwire layers (slime, honey, ice, stained and tinted glass,
 * water and every waterlogged block) are drawn with plain alpha blending, as a chunk mesh's translucent layer is, not with
 * Flywheel's order-independent translucency, which Flywheel's own chunk materials ask for: in the pack (both Flywheel
 * backends, Fancy and Fabulous, with or without Colorful Lighting) that pass left every translucent block of an instanced
 * ship invisible. The ships in view are drawn from the farthest to the nearest ({@code FlywheelShips}), the faces of one
 * model from its middle outward ({@link DrawOrder#fromTheMiddle}).
 *
 * <p><b>Biome tints</b> (0.1.36). A quad tinted by the biome's grass, foliage or water colour (vanilla's three
 * resolvers, whatever block asks for them: grass, ferns, leaves, vines, sugar cane, water and waterlogged blocks...) is
 * baked white into a mesh of its own, one per tint and material, whose light shader ({@code shipyard_grass.glsl},
 * {@code _foliage}, {@code _water}) multiplies the fragment by that colour as each instance carries it: so every ship of
 * a family takes its own biome's colours, eased when it moves ({@link InstancedShips}). A tint a block colour handler
 * changes on the way (not the resolver's colour itself), any other resolver and any colour that isn't a biome's
 * (redstone dust by power, a lily pad, stems) is baked as Valkyrien Skies' own draw shows it: the colour at the ship's
 * place in the shipyard.
 */
final class ShipModels {
    /** What a quad's colour comes from: the instance's grass, foliage or water colour, or nothing (baked). */
    enum Tint {
        NONE("light/shipyard.glsl"), GRASS("light/shipyard_grass.glsl"), FOLIAGE("light/shipyard_foliage.glsl"), WATER("light/shipyard_water.glsl");

        /** Each fragment lit from its own ship's shipyard cells (the instance carries the ship's corner there), then tinted. */
        final LightShader light;

        Tint(String path) {
            this.light = new SimpleLightShader(new ResourceLocation("camafy", path));
        }

        static Tint of(ColorResolver resolver) {
            if (resolver == BiomeColors.GRASS_COLOR_RESOLVER) return GRASS;
            if (resolver == BiomeColors.FOLIAGE_COLOR_RESOLVER) return FOLIAGE;
            if (resolver == BiomeColors.WATER_COLOR_RESOLVER) return WATER;
            return NONE;
        }
    }

    private static final Tint[] TINTS = Tint.values();
    /** Flywheel's chunk material -> ours, one per tint. One object per kind, so draws batch. */
    private static final Map<Material, Material[]> MATERIALS = new IdentityHashMap<>();
    /** Buffers reused from bake to bake (bakes run on the client thread, one at a time). */
    private static final List<BufferBuilder> POOL = new ArrayList<>();

    private ShipModels() {
    }

    /**
     * A family's models: its solid and cut-out meshes, and its translucent ones (null when it has none), each drawn from
     * an instancer of its own. Flywheel draws by bias, then by a mesh's place in its model, then by material: the
     * translucent model's instancer has the higher bias so every family's translucent faces come after every family's
     * solid ones, as a chunk's translucent layer comes after its solid layers. In one model the translucent meshes could
     * come first (meshes are in the order their materials first appear in the box) and, writing depth like a chunk's
     * translucent layer, hide what is behind them: a beacon or a lantern in a box of stained glass was not drawn.
     */
    record Baked(@Nullable Model opaque, @Nullable Model translucent) {
    }

    /** The models' meshes in draw order: each mesh's material transparency and vertex count (debug). */
    static String describe(Baked baked) {
        StringBuilder out = new StringBuilder();
        for (Model model : new Model[]{baked.opaque(), baked.translucent()}) {
            out.append(out.length() == 0 ? "solid [" : " | translucent [");
            if (model != null) {
                for (Model.ConfiguredMesh mesh : model.meshes()) {
                    out.append(' ').append(mesh.material().transparency()).append('x').append(mesh.mesh().vertexCount());
                }
            }
            out.append(" ]");
        }
        return out.toString();
    }

    static Baked bake(ShipContent content, ClientLevel level, int refX, int refY, int refZ) {
        byte[] light = ownLight(content);
        ShipLevel virtual = ShipLevel.of(content, level, refX, refY, refZ, light);
        Emitter emitter = new Emitter(virtual);
        BlockRenderDispatcher dispatcher = Minecraft.getInstance().getBlockRenderer();
        ModelBlockRenderer blockRenderer = dispatcher.getModelRenderer();
        RandomSource random = RandomSource.create();
        PoseStack poseStack = new PoseStack();
        boolean useAo = Minecraft.useAmbientOcclusion();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        ModelBlockRenderer.enableCaching();
        try {
            for (int y = 0; y < content.sizeY; y++) {
                for (int z = 0; z < content.sizeZ; z++) {
                    for (int x = 0; x < content.sizeX; x++) {
                        BlockState state = content.state(x, y, z);
                        if (state.isAir() || !ShipContent.drawnByModel(state)) continue;
                        pos.set(x, y, z);
                        BlockPos at = pos.immutable();
                        FluidState fluid = state.getFluidState();
                        if (!fluid.isEmpty()) liquid(emitter, virtual, dispatcher, at, state, fluid);
                        if (state.getRenderShape() != RenderShape.MODEL) continue;
                        long seed = state.getSeed(at);
                        BakedModel model = dispatcher.getBlockModel(state);
                        ModelData data = model.getModelData(virtual, at, state, ModelData.EMPTY);
                        random.setSeed(seed);
                        boolean defaultAo = useAo && state.getLightEmission(virtual, at) == 0;
                        for (RenderType layer : model.getRenderTypes(state, random, data)) {
                            emitter.block(state, at, layer, defaultAo && model.useAmbientOcclusion(state, layer));
                            poseStack.pushPose();
                            poseStack.translate(x, y, z);
                            blockRenderer.tesselateBlock(virtual, model, state, at, poseStack, emitter, true, random, seed, OverlayTexture.NO_OVERLAY, data, layer);
                            poseStack.popPose();
                        }
                    }
                }
            }
            return emitter.end();
        } finally {
            ModelBlockRenderer.clearCache();
            emitter.discard();
        }
    }

    /**
     * A block's liquid, through vanilla's liquid renderer as a chunk mesh draws it. Its colour is looked at first: the
     * resolver's colour unchanged (vanilla water and anything tinted like it) goes white into that tint's mesh; any other
     * colour (lava, a modded liquid's own) is baked.
     */
    private static void liquid(Emitter emitter, ShipLevel virtual, BlockRenderDispatcher dispatcher, BlockPos pos, BlockState state, FluidState fluid) {
        RenderType layer = ItemBlockRenderTypes.getRenderLayer(fluid);
        virtual.whiteTints = true;
        virtual.asked = Tint.NONE;
        int colour = IClientFluidTypeExtensions.of(fluid).getTintColor(fluid, virtual, pos);
        Tint tint = virtual.asked != Tint.NONE && (colour & 0xFFFFFF) == 0xFFFFFF ? virtual.asked : Tint.NONE;
        virtual.whiteTints = tint != Tint.NONE;
        try {
            BufferBuilder buffer = emitter.buffer(layer, true, false, tint);
            if (buffer == null) return;
            // the liquid renderer writes positions within the 16-block section (x & 15): moved back to the block's place
            Offset offset = new Offset(buffer, pos.getX() - (pos.getX() & 15), pos.getY() - (pos.getY() & 15), pos.getZ() - (pos.getZ() & 15));
            dispatcher.renderLiquid(pos, virtual, offset, state, fluid);
        } finally {
            virtual.whiteTints = true;
            virtual.asked = Tint.NONE;
        }
    }

    /** Our material for a chunk layer and tint, or null when Flywheel has none for the layer. */
    private static @Nullable Material material(RenderType chunkLayer, boolean shaded, boolean ambientOcclusion, Tint tint) {
        Material base = ModelUtil.getMaterial(chunkLayer, shaded, ambientOcclusion);
        if (base == null) return null;
        synchronized (MATERIALS) {
            Material[] byTint = MATERIALS.computeIfAbsent(base, b -> new Material[TINTS.length]);
            Material out = byTint[tint.ordinal()];
            if (out == null) {
                // shading is in the vertex colours, in the ship's frame (see the class comment)
                SimpleMaterial.Builder builder = SimpleMaterial.builderOf(base).light(tint.light).cardinalLightingMode(CardinalLightingMode.OFF);
                // translucent and tripwire layers blended as a chunk mesh's translucent layer is (see the class comment)
                if (base.transparency() == Transparency.ORDER_INDEPENDENT) builder.transparency(Transparency.TRANSLUCENT);
                out = builder.build();
                byTint[tint.ordinal()] = out;
            }
            return out;
        }
    }

    /**
     * Collects the quads of the blocks, one buffer per material and tint, as Flywheel's mesh emitters do. A tinted quad
     * whose colour came straight from one of the three biome resolvers goes white into that tint's buffer.
     */
    private static final class Emitter implements VertexConsumer {
        private final ShipLevel virtual;
        private final Map<Material, BufferBuilder> buffers = new LinkedHashMap<>();
        private final List<BufferBuilder> taken = new ArrayList<>();
        private BlockState state;
        private BlockPos pos;
        private RenderType layer;
        private boolean defaultAo;

        Emitter(ShipLevel virtual) {
            this.virtual = virtual;
        }

        void block(BlockState state, BlockPos pos, RenderType layer, boolean defaultAo) {
            this.state = state;
            this.pos = pos;
            this.layer = layer;
            this.defaultAo = defaultAo;
            virtual.asked = Tint.NONE;
        }

        @Nullable BufferBuilder buffer(RenderType layer, boolean shade, boolean ao, Tint tint) {
            Material material = material(layer, shade, ao, tint);
            if (material == null) return null;
            BufferBuilder buffer = buffers.get(material);
            if (buffer == null) {
                buffer = POOL.isEmpty() ? new BufferBuilder(4096) : POOL.remove(POOL.size() - 1);
                taken.add(buffer);
                buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
                buffers.put(material, buffer);
            }
            return buffer;
        }

        /**
         * The tint a quad's colour came from, taking what the virtual level saw asked for since the last quad. White
         * from a resolver: that resolver's tint. A resolver's white changed by the block's colour handler: the quad's
         * real colour, worked out again with real tints, into {@code rgb}.
         */
        private Tint tint(BakedQuad quad, float[] rgb) {
            Tint asked = virtual.asked;
            virtual.asked = Tint.NONE;
            if (!quad.isTinted() || asked == Tint.NONE) return Tint.NONE;
            if (rgb[0] >= 0.999F && rgb[1] >= 0.999F && rgb[2] >= 0.999F) return asked;
            virtual.whiteTints = false;
            try {
                int colour = Minecraft.getInstance().getBlockColors().getColor(state, virtual, pos, quad.getTintIndex());
                rgb[0] = (colour >> 16 & 255) / 255.0F;
                rgb[1] = (colour >> 8 & 255) / 255.0F;
                rgb[2] = (colour & 255) / 255.0F;
            } finally {
                virtual.whiteTints = true;
                virtual.asked = Tint.NONE;
            }
            return Tint.NONE;
        }

        private @Nullable BufferBuilder buffer(BakedQuad quad, Tint tint) {
            return buffer(layer, quad.isShade(), quad.hasAmbientOcclusion() && defaultAo, tint);
        }

        @Override
        public void putBulkData(PoseStack.Pose pose, BakedQuad quad, float red, float green, float blue, int light, int overlay) {
            float[] rgb = {red, green, blue};
            Tint tint = tint(quad, rgb);
            BufferBuilder buffer = buffer(quad, tint);
            if (buffer != null) buffer.putBulkData(pose, quad, rgb[0], rgb[1], rgb[2], light, overlay);
        }

        @Override
        public void putBulkData(PoseStack.Pose pose, BakedQuad quad, float red, float green, float blue, float alpha, int light, int overlay, boolean readExistingColor) {
            float[] rgb = {red, green, blue};
            Tint tint = tint(quad, rgb);
            BufferBuilder buffer = buffer(quad, tint);
            if (buffer != null) buffer.putBulkData(pose, quad, rgb[0], rgb[1], rgb[2], alpha, light, overlay, readExistingColor);
        }

        @Override
        public void putBulkData(PoseStack.Pose pose, BakedQuad quad, float[] brightness, float red, float green, float blue, int[] lights, int overlay, boolean readExistingColor) {
            float[] rgb = {red, green, blue};
            Tint tint = tint(quad, rgb);
            BufferBuilder buffer = buffer(quad, tint);
            if (buffer != null) buffer.putBulkData(pose, quad, brightness, rgb[0], rgb[1], rgb[2], lights, overlay, readExistingColor);
        }

        @Override
        public void putBulkData(PoseStack.Pose pose, BakedQuad quad, float[] brightness, float red, float green, float blue, float alpha, int[] lights, int overlay, boolean readExistingColor) {
            float[] rgb = {red, green, blue};
            Tint tint = tint(quad, rgb);
            BufferBuilder buffer = buffer(quad, tint);
            if (buffer != null) buffer.putBulkData(pose, quad, brightness, rgb[0], rgb[1], rgb[2], alpha, lights, overlay, readExistingColor);
        }

        /** The meshes, one per buffer that got anything: the translucent ones in a model of their own (see {@link Baked}). */
        Baked end() {
            List<Model.ConfiguredMesh> opaque = new ArrayList<>();
            List<Model.ConfiguredMesh> translucent = new ArrayList<>();
            for (Map.Entry<Material, BufferBuilder> e : buffers.entrySet()) {
                BufferBuilder.RenderedBuffer rendered = e.getValue().endOrDiscardIfEmpty();
                if (rendered == null) continue;
                try {
                    boolean solid = e.getKey().transparency() == Transparency.OPAQUE;
                    (solid ? opaque : translucent).add(new Model.ConfiguredMesh(e.getKey(), mesh(rendered, "camafy instanced ship, " + e.getKey(), !solid)));
                } finally {
                    rendered.release();
                }
            }
            buffers.clear();
            return new Baked(opaque.isEmpty() ? null : new SimpleModel(opaque), translucent.isEmpty() ? null : new SimpleModel(translucent));
        }

        /** Gives the buffers back to the pool (a buffer still building after a failure is ended and dropped first). */
        void discard() {
            for (BufferBuilder buffer : buffers.values()) {
                BufferBuilder.RenderedBuffer rendered = buffer.endOrDiscardIfEmpty();
                if (rendered != null) rendered.release();
            }
            buffers.clear();
            POOL.addAll(taken);
            taken.clear();
        }

        // only putBulkData is used by the block renderer; the liquid renderer writes through an Offset to a buffer
        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            throw new UnsupportedOperationException("ship model emitter: putBulkData only");
        }

        @Override
        public VertexConsumer color(int red, int green, int blue, int alpha) {
            throw new UnsupportedOperationException("ship model emitter: putBulkData only");
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            throw new UnsupportedOperationException("ship model emitter: putBulkData only");
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            throw new UnsupportedOperationException("ship model emitter: putBulkData only");
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            throw new UnsupportedOperationException("ship model emitter: putBulkData only");
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            throw new UnsupportedOperationException("ship model emitter: putBulkData only");
        }

        @Override
        public void endVertex() {
            throw new UnsupportedOperationException("ship model emitter: putBulkData only");
        }

        @Override
        public void defaultColor(int red, int green, int blue, int alpha) {
        }

        @Override
        public void unsetDefaultColor() {
        }
    }

    /** Where each quad's middle is: the mean of its four corners (a vertex starts with its position). */
    private static float[] quadCentres(long ptr, long stride, int quads) {
        float[] out = new float[quads * 3];
        for (int quad = 0; quad < quads; quad++) {
            for (int axis = 0; axis < 3; axis++) {
                float sum = 0;
                for (int corner = 0; corner < 4; corner++) sum += MemoryUtil.memGetFloat(ptr + stride * (quad * 4L + corner) + axis * 4L);
                out[quad * 3 + axis] = sum / 4;
            }
        }
        return out;
    }

    /** A chunk-format vertex buffer as a Flywheel mesh (Flywheel's own {@code MeshHelper.blockVerticesToMesh}), its quads sorted if asked. */
    private static SimpleQuadMesh mesh(BufferBuilder.RenderedBuffer rendered, String descriptor, boolean sorted) {
        BufferBuilder.DrawState draw = rendered.drawState();
        int vertices = draw.vertexCount();
        long srcStride = draw.format().getVertexSize();
        VertexView view = new NoOverlayVertexView();
        long dstStride = view.stride();
        ByteBuffer src = rendered.vertexBuffer();
        MemoryBlock dst = MemoryBlock.mallocTracked((long) vertices * dstStride);
        long srcPtr = MemoryUtil.memAddress(src);
        long dstPtr = dst.ptr();
        long copy = Math.min(dstStride, 31L);
        int[] order = sorted ? DrawOrder.fromTheMiddle(quadCentres(srcPtr, srcStride, vertices / 4)) : null;
        for (int i = 0; i < vertices; i++) {
            long from = order == null ? i : order[i >> 2] * 4L + (i & 3);
            MemoryUtil.memCopy(srcPtr + srcStride * from, dstPtr + dstStride * i, copy);
        }
        view.ptr(dstPtr);
        view.vertexCount(vertices);
        view.nativeMemoryOwner(dst);
        return new SimpleQuadMesh(view, descriptor);
    }

    /** Moves the liquid renderer's section-relative positions to the block's place in the model. */
    private static final class Offset implements VertexConsumer {
        private final VertexConsumer to;
        private final double dx, dy, dz;

        Offset(VertexConsumer to, double dx, double dy, double dz) {
            this.to = to;
            this.dx = dx;
            this.dy = dy;
            this.dz = dz;
        }

        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            to.vertex(x + dx, y + dy, z + dz);
            return this;
        }

        @Override
        public VertexConsumer color(int red, int green, int blue, int alpha) {
            to.color(red, green, blue, alpha);
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            to.uv(u, v);
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            to.overlayCoords(u, v);
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            to.uv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            to.normal(x, y, z);
            return this;
        }

        @Override
        public void endVertex() {
            to.endVertex();
        }

        @Override
        public void defaultColor(int red, int green, int blue, int alpha) {
            to.defaultColor(red, green, blue, alpha);
        }

        @Override
        public void unsetDefaultColor() {
            to.unsetDefaultColor();
        }
    }

    /**
     * The block light the ship's own light sources give, on a grid one cell bigger than the ship's box on every side
     * (the faces on the outside of the hull read the cell in front of them): each source's emission, one less per step
     * through cells that aren't solid.
     */
    private static byte[] ownLight(ShipContent c) {
        int px = c.sizeX + 2, py = c.sizeY + 2, pz = c.sizeZ + 2;
        byte[] light = new byte[px * py * pz];
        IntArrayFIFOQueue queue = new IntArrayFIFOQueue();
        for (int y = 0; y < c.sizeY; y++) {
            for (int z = 0; z < c.sizeZ; z++) {
                for (int x = 0; x < c.sizeX; x++) {
                    int id = c.states[(y * c.sizeZ + z) * c.sizeX + x];
                    if (id == 0) continue;
                    int emission = c.state(x, y, z).getLightEmission();
                    if (emission <= 0) continue;
                    int index = ((y + 1) * pz + (z + 1)) * px + (x + 1);
                    light[index] = (byte) Math.min(15, emission);
                    queue.enqueue(index);
                }
            }
        }
        if (queue.isEmpty()) return light;
        int[] steps = {1, -1, px, -px, px * pz, -px * pz};
        while (!queue.isEmpty()) {
            int index = queue.dequeueInt();
            int here = light[index];
            if (here <= 1) continue;
            int x = index % px, z = (index / px) % pz, y = index / (px * pz);
            for (int s = 0; s < 6; s++) {
                int nx = x + (s == 0 ? 1 : s == 1 ? -1 : 0);
                int nz = z + (s == 2 ? 1 : s == 3 ? -1 : 0);
                int ny = y + (s == 4 ? 1 : s == 5 ? -1 : 0);
                if (nx < 0 || ny < 0 || nz < 0 || nx >= px || ny >= py || nz >= pz) continue;
                int next = index + steps[s];
                if (light[next] >= here - 1) continue;
                BlockState state = c.state(nx - 1, ny - 1, nz - 1);
                if (!state.isAir() && state.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) continue;
                light[next] = (byte) (here - 1);
                queue.enqueue(next);
            }
        }
        return light;
    }

    /** The ship alone, at positions relative to its box's lowest corner. */
    private static final class ShipLevel extends VirtualBlockGetter {
        private final ShipContent content;
        private final ClientLevel level;
        private final int refX, refY, refZ;
        /** While set, the three biome resolvers answer white (the colour is the instance's); otherwise the real colour. */
        boolean whiteTints = true;
        /** The biome resolver last asked for while {@link #whiteTints} was set (read and cleared by the emitter). */
        Tint asked = Tint.NONE;

        private ShipLevel(ShipContent content, ClientLevel level, int refX, int refY, int refZ, byte[] light) {
            super(pos -> lightAt(content, light, pos), pos -> 0);
            this.content = content;
            this.level = level;
            this.refX = refX;
            this.refY = refY;
            this.refZ = refZ;
        }

        static ShipLevel of(ShipContent content, ClientLevel level, int refX, int refY, int refZ, byte[] light) {
            return new ShipLevel(content, level, refX, refY, refZ, light);
        }

        private static int lightAt(ShipContent c, byte[] light, BlockPos pos) {
            int x = pos.getX() + 1, y = pos.getY() + 1, z = pos.getZ() + 1;
            if (x < 0 || y < 0 || z < 0 || x >= c.sizeX + 2 || y >= c.sizeY + 2 || z >= c.sizeZ + 2) return 0;
            return light[(y * (c.sizeZ + 2) + z) * (c.sizeX + 2) + x];
        }

        @Override
        public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return content.state(pos);
        }

        /**
         * The three biome resolvers: white, noting which was asked (the instance carries the colour). Anything else:
         * the tint of one of the family's ships where it sits in the shipyard (what its chunk meshes are tinted with).
         */
        @Override
        public int getBlockTint(BlockPos pos, ColorResolver resolver) {
            if (whiteTints) {
                Tint tint = Tint.of(resolver);
                if (tint != Tint.NONE) {
                    asked = tint;
                    return 0xFFFFFF;
                }
            }
            return level.getBlockTint(new BlockPos(pos.getX() + refX, pos.getY() + refY, pos.getZ() + refZ), resolver);
        }

        /** Vanilla's directional shade, by the face's direction in the ship (as a chunk mesh of the ship has it). */
        @Override
        public float getShade(Direction direction, boolean shade) {
            return level.getShade(direction, shade);
        }

        @Override
        public int getHeight() {
            return Math.max(16, content.sizeY + 2);
        }

        @Override
        public int getMinBuildHeight() {
            return -1;
        }
    }
}
