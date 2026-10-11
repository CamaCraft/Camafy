package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.ShipJukebox;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A playing jukebox on a Valkyrien Skies ship resumes its disc for the players watching it ({@link ShipJukebox}): each
 * jukebox block entity remembers whether it has done so (not saved: a ship coming back into range resumes again), and
 * a disc it starts itself counts as done (vanilla sends that one). Plain Mixin into vanilla; applied only with
 * Valkyrien Skies ({@code CamafyMixinPlugin}).
 */
@Mixin(JukeboxBlockEntity.class)
public abstract class JukeboxBlockEntityShipMixin implements ShipJukebox.Playing {

    @Shadow
    private long tickCount;
    @Shadow
    private long recordStartedTick;

    @Unique
    private boolean camafy$announced;
    @Unique
    private int camafy$waited;

    @Override
    public boolean camafy$announced() {
        return camafy$announced;
    }

    @Override
    public void camafy$setAnnounced(boolean announced) {
        camafy$announced = announced;
    }

    @Override
    public long camafy$elapsedTicks() {
        return tickCount - recordStartedTick;
    }

    @Override
    public int camafy$waited(int add) {
        camafy$waited += add;
        return camafy$waited;
    }

    @Inject(method = "startPlaying", at = @At("TAIL"))
    private void camafy$startedHere(CallbackInfo ci) {
        camafy$announced = true;
    }

    @Inject(method = "playRecordTick", at = @At("HEAD"))
    private static void camafy$resumeOnShip(Level level, BlockPos pos, BlockState state, JukeboxBlockEntity jukebox, CallbackInfo ci) {
        ShipJukebox.tick(level, pos, jukebox);
    }
}
