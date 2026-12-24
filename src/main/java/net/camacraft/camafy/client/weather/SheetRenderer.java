package net.camacraft.camafy.client.weather;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Vanilla's rain and snow sheet ({@code LevelRenderer.renderSnowAndRain}), the same geometry,
 * scrolling, lighting and render state, with one change: each column has its own level and style,
 * so weather can start and stop inside the 5 or 10 blocks around the camera the sheet covers.
 */
final class SheetRenderer {
    static final int NONE = 0, RAIN = 1, SNOW = 2;
    /** The bits of a light packed by the game ({@code LightTexture.pack}: block light in 4-7, sky light in 20-23). */
    private static final int VANILLA_LIGHT_BITS = 0x00F000F0;

    /** A column's style (written into {@code style[0]}) and level, 0 to 1. {@code at} is the column at the sheet's bottom. */
    interface Columns {
        float sample(int x, int z, BlockPos.MutableBlockPos at, int[] style);
    }

    private static final float[] SIZE_X = new float[1024];
    private static final float[] SIZE_Z = new float[1024];

    static {
        for (int i = 0; i < 32; ++i) {
            for (int j = 0; j < 32; ++j) {
                float f = j - 16, f1 = i - 16;
                float f2 = Mth.sqrt(f * f + f1 * f1);
                SIZE_X[i << 5 | j] = -f1 / f2;
                SIZE_Z[i << 5 | j] = f / f2;
            }
        }
    }

    private SheetRenderer() {}

    static void draw(ClientLevel level, LightTexture light, float partialTick, double camX, double camY, double camZ, int ticks,
                     ResourceLocation rainTexture, ResourceLocation snowTexture, float speed, Columns columns) {
        light.turnOnLightLayer();
        int cx = Mth.floor(camX), cy = Mth.floor(camY), cz = Mth.floor(camZ);
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder buffer = tesselator.getBuilder();
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.enableDepthTest();
        int r = Minecraft.useFancyGraphics() ? 10 : 5;
        RenderSystem.depthMask(Minecraft.useShaderTransparency());
        int current = -1;
        float time = ticks + partialTick;
        RenderSystem.setShader(GameRenderer::getParticleShader);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int[] style = new int[1];
        // a sheet hangs from the clouds: nothing falls above their base (0.1.168)
        float clouds = level.effects().getCloudHeight();
        int highest = Float.isNaN(clouds) ? Integer.MAX_VALUE : Mth.floor(clouds);

        for (int z = cz - r; z <= cz + r; ++z) {
            for (int x = cx - r; x <= cx + r; ++x) {
                int height = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                int bottom = Math.max(cy - r, height);
                int top = Math.min(Math.max(cy + r, height), highest);
                if (bottom >= top) continue;
                pos.set(x, bottom, z);
                style[0] = NONE;
                float alpha = columns.sample(x, z, pos, style);
                if (style[0] == NONE || alpha <= 0.001F) continue;
                int idx = (z - cz + 16) * 32 + x - cx + 16;
                double sx = SIZE_X[idx] * 0.5, sz = SIZE_Z[idx] * 0.5;
                RandomSource random = RandomSource.create((long) (x * x * 3121 + x * 45238971 ^ z * z * 418711 + z * 13761));
                if (style[0] != current) {
                    if (current >= 0) tesselator.end();
                    current = style[0];
                    RenderSystem.setShaderTexture(0, current == RAIN ? rainTexture : snowTexture);
                    buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
                }
                double dx = x + 0.5 - camX, dz = z + 0.5 - camZ;
                float dist = (float) Math.sqrt(dx * dx + dz * dz) / r;
                pos.set(x, Math.max(height, cy), z);
                int packed = LevelRenderer.getLightColor(level, pos);
                double x0 = x - camX - sx + 0.5, x1 = x - camX + sx + 0.5;
                double z0 = z - camZ - sz + 0.5, z1 = z - camZ + sz + 0.5;
                double yb = bottom - camY, yt = top - camY;
                if (current == RAIN) {
                    int phase = ticks + x * x * 3121 + x * 45238971 + z * z * 418711 + z * 13761 & 31;
                    float v = -((float) phase + partialTick) / 32.0F * (3.0F + random.nextFloat()) * speed;
                    float a = ((1.0F - dist * dist) * 0.5F + 0.5F) * alpha;
                    buffer.vertex(x0, yt, z0).uv(0.0F, bottom * 0.25F + v).color(1.0F, 1.0F, 1.0F, a).uv2(packed).endVertex();
                    buffer.vertex(x1, yt, z1).uv(1.0F, bottom * 0.25F + v).color(1.0F, 1.0F, 1.0F, a).uv2(packed).endVertex();
                    buffer.vertex(x1, yb, z1).uv(1.0F, top * 0.25F + v).color(1.0F, 1.0F, 1.0F, a).uv2(packed).endVertex();
                    buffer.vertex(x0, yb, z0).uv(0.0F, top * 0.25F + v).color(1.0F, 1.0F, 1.0F, a).uv2(packed).endVertex();
                } else {
                    float v = -((float) (ticks & 511) + partialTick) / 512.0F * speed;
                    float u = (float) (random.nextDouble() + time * 0.01 * random.nextGaussian());
                    float w = (float) (random.nextDouble() + (time * (float) random.nextGaussian()) * 0.001);
                    float a = ((1.0F - dist * dist) * 0.3F + 0.5F) * alpha;
                    int lu, lv;
                    if ((packed & ~VANILLA_LIGHT_BITS) == 0) {
                        // vanilla's snow is lit a quarter of the way up to full, sky and block alike
                        int sky = packed >> 16 & 0xFFFF, block = packed & 0xFFFF;
                        lv = (sky * 3 + 240) / 4;
                        lu = (block * 3 + 240) / 4;
                    } else {
                        // a light packed by another mod (Colorful Lighting's coloured light, 0.1.120): that arithmetic turned
                        // it into a lightmap coordinate off the map, and the flakes were drawn black; it is passed as it is
                        lu = packed & 0xFFFF;
                        lv = packed >>> 16;
                    }
                    buffer.vertex(x0, yt, z0).uv(0.0F + u, bottom * 0.25F + v + w).color(1.0F, 1.0F, 1.0F, a).uv2(lu, lv).endVertex();
                    buffer.vertex(x1, yt, z1).uv(1.0F + u, bottom * 0.25F + v + w).color(1.0F, 1.0F, 1.0F, a).uv2(lu, lv).endVertex();
                    buffer.vertex(x1, yb, z1).uv(1.0F + u, top * 0.25F + v + w).color(1.0F, 1.0F, 1.0F, a).uv2(lu, lv).endVertex();
                    buffer.vertex(x0, yb, z0).uv(0.0F + u, top * 0.25F + v + w).color(1.0F, 1.0F, 1.0F, a).uv2(lu, lv).endVertex();
                }
            }
        }
        if (current >= 0) tesselator.end();
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        light.turnOffLightLayer();
    }
}
