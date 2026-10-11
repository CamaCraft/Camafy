package net.camacraft.camafy.mixin.client;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

/** The discs the client plays, by jukebox position ({@code client.vs.ShipJukeboxClient}). */
@Mixin(LevelRenderer.class)
public interface LevelRendererRecordsAccessor {
    @Accessor("playingRecords")
    Map<BlockPos, SoundInstance> camafy$playingRecords();
}
