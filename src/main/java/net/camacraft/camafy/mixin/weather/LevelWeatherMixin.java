package net.camacraft.camafy.mixin.weather;

import net.camacraft.camafy.weather.impl.LevelWeatherSlot;
import net.camacraft.camafy.weather.impl.WeatherHooks;
import net.camacraft.camafy.weather.impl.WeatherLevelAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Local weather at the root: vanilla's rain and thunder levels answer for the level's weather
 * context (see {@code WeatherHooks}), and {@code isRainingAt} for its own position. The two
 * redirects replace the interpolation inside {@code getRainLevel}/{@code getThunderLevel}, so
 * nothing is allocated on these hot paths; {@code isRaining}, {@code isThundering} and everything
 * built on them follow.
 */
@Mixin(Level.class)
public abstract class LevelWeatherMixin implements WeatherLevelAccess {
    @Unique
    private final LevelWeatherSlot camafy$weatherSlot = new LevelWeatherSlot();

    @Shadow
    protected float rainLevel;

    @Override
    public LevelWeatherSlot camafy$weatherSlot() {
        return camafy$weatherSlot;
    }

    @Redirect(method = "getRainLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;lerp(FFF)F"))
    private float camafy$localRainLevel(float delta, float from, float to) {
        return WeatherHooks.rainLevel((Level) (Object) this, delta, Mth.lerp(delta, from, to));
    }

    @Redirect(method = "getThunderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;lerp(FFF)F"))
    private float camafy$localThunderLevel(float delta, float from, float to) {
        return WeatherHooks.thunderLevel((Level) (Object) this, delta, Mth.lerp(delta, from, to));
    }

    @Inject(method = "isRainingAt", at = @At("HEAD"), cancellable = true)
    private void camafy$localRainingAt(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        int answer = WeatherHooks.isRainingAtStart((Level) (Object) this, pos, this.rainLevel);
        if (answer >= 0) cir.setReturnValue(answer == 1);
    }

    @Inject(method = "isRainingAt", at = @At("RETURN"))
    private void camafy$localRainingAtEnd(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        WeatherHooks.isRainingAtEnd((Level) (Object) this);
    }
}
