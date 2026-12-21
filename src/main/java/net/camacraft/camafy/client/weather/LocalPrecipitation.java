package net.camacraft.camafy.client.weather;

import net.camacraft.camafy.weather.CellProfile;
import net.camacraft.camafy.weather.Precipitation;
import net.camacraft.camafy.weather.WeatherCell;
import net.camacraft.camafy.weather.Weathers;
import net.camacraft.camafy.weather.impl.WeatherMath;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Vanilla's rain and snow, drawn per position when a cell is near the camera: the sheet
 * ({@code renderSnowAndRain}), the splashes and the rain sounds ({@code tickRain}), each column
 * at the rain level of its own position, with vanilla's textures, snow in cold biomes, and the
 * edges of cells fading across the sheet. Only runs when a cell that has a say in precipitation
 * is within reach of the sheet; everywhere else vanilla's own code runs untouched.
 */
final class LocalPrecipitation {
    private static final ResourceLocation RAIN = ResourceLocation.fromNamespaceAndPath("minecraft", "textures/environment/rain.png");
    private static final ResourceLocation SNOW = ResourceLocation.fromNamespaceAndPath("minecraft", "textures/environment/snow.png");
    /** How far past a cell's edge vanilla's sheet (10 blocks) and splashes (10) still see it. */
    private static final double REACH = 12.0;

    private int rainSoundTime;
    private final RandomSource accept = RandomSource.create();

    /** Whether a cell with a say in precipitation reaches the sheet around the camera. */
    boolean active(ClientWeatherState state, double camX, double camZ) {
        for (ClientCell c : state.cells) {
            if (!c.hidesVanilla && !c.profile().affectsPrecipitation()) continue;
            if (c.fade() <= 0 && c.prevFade <= 0) continue;
            if (-c.insideBy(camX, camZ) <= REACH) return true;
        }
        return false;
    }

    /** The rain level of vanilla's rain at a column, with cells that draw their own precipitation hiding it. */
    static float level(ClientWeatherState state, double x, double y, double z, float partialTick, float background) {
        float v = background;
        for (WeatherCell cell : state.candidates(x, z)) {
            float i = cell.precipitationIntensityAt(x, y, z, partialTick);
            CellProfile p = cell.profile();
            if (i <= 0.0F) {
                // a replacing cell at its overcast takes the background's rain away where it stands
                if (p.replacesBackground()) {
                    float a = cell.ambienceIntensityAt(x, y, z, partialTick);
                    if (a > 0.0F) v = v + (0.0F - v) * a;
                }
                continue;
            }
            boolean hides = cell instanceof ClientCell cc && cc.hidesVanilla;
            float target = hides ? 0.0F : p.rain();
            v = hides || p.replacesBackground() ? v + (target - v) * i : Math.max(v, target * i);
        }
        return v;
    }

    /** What falls at a column: the cells' rule, else the biome's (vanilla's). */
    static Precipitation kind(ClientWeatherState state, ClientLevel level, BlockPos pos, float partialTick) {
        double x = pos.getX() + 0.5, z = pos.getZ() + 0.5;
        WeatherCell[] cells = state.candidates(x, z);
        // the cell's rule through its type's snow line (0.1.64), else the season's (Serene Seasons: a temperate biome
        // snowing in winter, a tropical one dry or wet at its peaks): the same answer as the server's
        return WeatherMath.resolvedKind(level, cells, pos, x, pos.getY(), z, partialTick);
    }

    void render(ClientWeatherState state, LightTexture light, float partialTick, double camX, double camY, double camZ, int ticks) {
        ClientLevel level = state.level;
        // Particle Rain draws the rain or snow it has the game's own sheet off for (0.1.158, patch particle_rain_local_rain):
        // its drops round a cell are that rain, and the sheet of that kind beside them was a second rain
        boolean rain = !ParticleRainLocalRain.drawsRain(), snow = !ParticleRainLocalRain.drawsSnow();
        if (!rain && !snow) return;
        float background = Weathers.withoutContext(level, () -> level.getRainLevel(partialTick));
        SheetRenderer.draw(level, light, partialTick, camX, camY, camZ, ticks, RAIN, SNOW, 1.0F, (x, z, at, style) -> {
            float v = level(state, x + 0.5, at.getY(), z + 0.5, partialTick, background);
            if (v <= 0.0F) return 0.0F;
            Precipitation kind = kind(state, level, at, partialTick);
            style[0] = kind == Precipitation.RAIN && rain ? SheetRenderer.RAIN : kind == Precipitation.SNOW && snow ? SheetRenderer.SNOW : SheetRenderer.NONE;
            return v;
        });
    }

    /** Vanilla's {@code tickRain}: splash particles where rain lands and the rain sounds, per position. */
    void tick(ClientWeatherState state, Camera camera, int ticks) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = state.level;
        float background = Weathers.withoutContext(level, () -> level.getRainLevel(1.0F));
        BlockPos cam = BlockPos.containing(camera.getPosition());
        // The strongest rain level within reach decides how many drops to try, as vanilla's one level does.
        float peak = background;
        for (ClientCell c : state.cells) {
            if (c.hidesVanilla || -c.insideBy(cam.getX(), cam.getZ()) > REACH) continue;
            peak = Math.max(peak, c.profile().rain() * c.peakPrecipitationIntensity());
        }
        float f = peak / (Minecraft.useFancyGraphics() ? 1.0F : 2.0F);
        if (f <= 0.0F) return;
        RandomSource random = RandomSource.create((long) ticks * 312987231L);
        // Particle Rain's own choices, as it makes them in the game's tickRain (0.1.158): no splashes of the game's with its
        // doDefaultSplashing off (its splatters and ripples are the splashes), the rain sound at its rainVolume
        ParticleStatus particles = ParticleRainLocalRain.gameSplashes() ? mc.options.particles().get() : ParticleStatus.MINIMAL;
        BlockPos soundAt = null;
        int drops = (int) (100.0F * f * f) / (particles == ParticleStatus.DECREASED ? 2 : 1);
        for (int j = 0; j < drops; ++j) {
            int dx = random.nextInt(21) - 10, dz = random.nextInt(21) - 10;
            BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, cam.offset(dx, 0, dz));
            if (top.getY() <= level.getMinBuildHeight() || top.getY() > cam.getY() + 10 || top.getY() < cam.getY() - 10) continue;
            if (kind(state, level, top, 1.0F) != Precipitation.RAIN) continue;
            float here = level(state, top.getX() + 0.5, top.getY(), top.getZ() + 0.5, 1.0F, background);
            if (accept.nextFloat() * peak >= here) continue;
            soundAt = top.below();
            if (particles == ParticleStatus.MINIMAL) break;
            double px = random.nextDouble(), pz = random.nextDouble();
            BlockState block = level.getBlockState(soundAt);
            FluidState fluid = level.getFluidState(soundAt);
            VoxelShape shape = block.getCollisionShape(level, soundAt);
            double py = Math.max(shape.max(Direction.Axis.Y, px, pz), fluid.getHeight(level, soundAt));
            ParticleOptions particle = !fluid.is(FluidTags.LAVA) && !block.is(Blocks.MAGMA_BLOCK) && !CampfireBlock.isLitCampfire(block)
                    ? ParticleTypes.RAIN : ParticleTypes.SMOKE;
            level.addParticle(particle, soundAt.getX() + px, soundAt.getY() + py, soundAt.getZ() + pz, 0.0, 0.0, 0.0);
        }
        if (soundAt != null && random.nextInt(3) < rainSoundTime++) {
            rainSoundTime = 0;
            if (soundAt.getY() > cam.getY() + 1 && level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, cam).getY() > Mth.floor((float) cam.getY())) {
                level.playLocalSound(soundAt, SoundEvents.WEATHER_RAIN_ABOVE, SoundSource.WEATHER, ParticleRainLocalRain.rainVolume(0.1F), 0.5F, false);
            } else {
                level.playLocalSound(soundAt, SoundEvents.WEATHER_RAIN, SoundSource.WEATHER, ParticleRainLocalRain.rainVolume(0.2F), 1.0F, false);
            }
        }
    }
}
