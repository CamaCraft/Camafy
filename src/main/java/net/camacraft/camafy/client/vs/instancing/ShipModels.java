package net.camacraft.camafy.client.vs.instancing;

import dev.engine_room.flywheel.api.material.Material;
import dev.engine_room.flywheel.api.model.Model;
import dev.engine_room.flywheel.api.material.LightShader;
import dev.engine_room.flywheel.lib.material.SimpleLightShader;
import dev.engine_room.flywheel.lib.material.SimpleMaterial;
import dev.engine_room.flywheel.lib.model.ModelUtil;
import dev.engine_room.flywheel.lib.model.baked.ForgeBlockModelBuilder;
import dev.engine_room.flywheel.lib.model.baked.VirtualBlockGetter;
import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bakes a family's Flywheel model from its {@link ShipContent}: Flywheel's own multi-block model builder over a virtual
 * level that holds just the ship (so faces between its blocks are culled and vanilla's ambient occlusion sees its own
 * blocks), at positions relative to the lowest corner of the ship's box. Liquids and translucent blocks are in it; blocks
 * that aren't drawn from a block model (chests, signs, banners...) are not, they keep their own renderers.
 *
 * <p>The meshes' materials are Flywheel's chunk materials with the light shader swapped for
 * {@code camafy:light/shipyard.glsl}: each fragment reads its own ship's light in the shipyard (see {@link ShipInstance}).
 * The vertices carry the light of the ship's own light sources (a flood fill through the ship's air, as vanilla's block
 * light spreads) and no sky light; the shader takes the larger of that and what it reads.
 */
final class ShipModels {
    private static final Map<Material, Material> SMOOTH = new IdentityHashMap<>();
    /** Each fragment lit from its own ship's shipyard cells (the instance carries the ship's corner there). */
    private static final LightShader SHIPYARD_LIGHT = new SimpleLightShader(new ResourceLocation("camafy", "light/shipyard.glsl"));

    private ShipModels() {
    }

    static Model bake(ShipContent content, ClientLevel level, int refX, int refY, int refZ) {
        byte[] light = ownLight(content);
        ShipLevel virtual = ShipLevel.of(content, level, refX, refY, refZ, light);
        List<BlockPos> positions = new ArrayList<>(content.blocks);
        for (int y = 0; y < content.sizeY; y++) {
            for (int z = 0; z < content.sizeZ; z++) {
                for (int x = 0; x < content.sizeX; x++) {
                    BlockState state = content.state(x, y, z);
                    if (!state.isAir() && ShipContent.drawnByModel(state)) positions.add(new BlockPos(x, y, z));
                }
            }
        }
        return new ForgeBlockModelBuilder(virtual, positions)
                .renderFluids(true)
                .materialFunc(ShipModels::material)
                .build();
    }

    /** Flywheel's material for a chunk layer, lit by the ship's own light at each fragment. One object per kind, so draws batch. */
    private static @Nullable Material material(RenderType chunkLayer, boolean shaded, boolean ambientOcclusion) {
        Material base = ModelUtil.getMaterial(chunkLayer, shaded, ambientOcclusion);
        if (base == null) return null;
        synchronized (SMOOTH) {
            return SMOOTH.computeIfAbsent(base, b -> SimpleMaterial.builderOf(b).light(SHIPYARD_LIGHT).build());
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

        /** The tint of one of the family's ships where it sits in the shipyard (what its chunk meshes are tinted with). */
        @Override
        public int getBlockTint(BlockPos pos, ColorResolver resolver) {
            return level.getBlockTint(new BlockPos(pos.getX() + refX, pos.getY() + refY, pos.getZ() + refZ), resolver);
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
