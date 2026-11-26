package net.camacraft.camafy.client.portal;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * The nether portal's model (both axes), wrapped while the patch {@code dyed_portals} is on: a portal block the client
 * knows a dye for ({@link DyedPortalsClient#dyeAt}) is drawn with the same quads on that dye's copy of the portal texture
 * ({@link DyedPortalTextures}); every other one with the model's own quads, untouched. The dye reaches the quads as
 * model data, asked by the chunk mesher for each block (vanilla's and Embeddium's alike), so nothing is tinted and the
 * block colours are not involved. The quads of each dye and side are made once per resource reload.
 *
 * @since 0.1.128
 */
final class DyedPortalModel extends BakedModelWrapper<BakedModel> {
    static final ModelProperty<Integer> DYE = new ModelProperty<>();
    private static final ResourceLocation PORTAL = new ResourceLocation("minecraft", "block/nether_portal");
    private static final int SIDES = 7;

    /** Per dye and side (six faces, then the unculled ones): the source list and its dyed copy. */
    private final AtomicReferenceArray<Object[]> dyed = new AtomicReferenceArray<>(16 * SIDES);

    DyedPortalModel(BakedModel original) {
        super(original);
    }

    @Override
    public @NotNull ModelData getModelData(@NotNull BlockAndTintGetter level, @NotNull BlockPos pos, @NotNull BlockState state, @NotNull ModelData modelData) {
        ModelData data = super.getModelData(level, pos, state, modelData);
        int dye = DyedPortalsClient.dyeAt(pos);
        return dye < 0 ? data : data.derive().with(DYE, dye).build();
    }

    @Override
    public @NotNull List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, @NotNull RandomSource rand,
                                             @NotNull ModelData extraData, @Nullable RenderType renderType) {
        List<BakedQuad> quads = super.getQuads(state, side, rand, extraData, renderType);
        Integer dye = extraData.get(DYE);
        if (dye == null || dye < 0 || dye > 15 || quads.isEmpty()) return quads;
        int slot = dye * SIDES + (side == null ? 6 : side.get3DDataValue());
        Object[] cached = dyed.get(slot);
        if (cached != null && cached[0] == quads) {
            @SuppressWarnings("unchecked")
            List<BakedQuad> out = (List<BakedQuad>) cached[1];
            return out;
        }
        TextureAtlasSprite to = DyedPortalTextures.sprite(dye);
        if (to == null) return quads;   // the textures were not made: purple, as without the patch
        List<BakedQuad> out = new ArrayList<>(quads.size());
        for (BakedQuad quad : quads) out.add(PORTAL.equals(quad.getSprite().contents().name()) ? remap(quad, to) : quad);
        List<BakedQuad> frozen = List.copyOf(out);
        dyed.set(slot, new Object[] {quads, frozen});
        return frozen;
    }

    /** The quad on another sprite: each vertex's texture coordinates moved from the old sprite's place in the atlas to the new one's. */
    static BakedQuad remap(BakedQuad quad, TextureAtlasSprite to) {
        TextureAtlasSprite from = quad.getSprite();
        int[] v = quad.getVertices().clone();
        int stride = v.length / 4;   // 8 ints a vertex in the block format: position 3, colour 1, texture 2, light 1, normal 1
        for (int i = 0; i < 4; i++) {
            int o = i * stride + 4;
            float u = Float.intBitsToFloat(v[o]);
            float w = Float.intBitsToFloat(v[o + 1]);
            v[o] = Float.floatToRawIntBits(to.getU(from.getUOffset(u)));
            v[o + 1] = Float.floatToRawIntBits(to.getV(from.getVOffset(w)));
        }
        return new BakedQuad(v, quad.getTintIndex(), quad.getDirection(), to, quad.isShade(), quad.hasAmbientOcclusion());
    }
}
