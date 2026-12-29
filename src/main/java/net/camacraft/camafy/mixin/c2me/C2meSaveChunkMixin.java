package net.camacraft.camafy.mixin.c2me;

import net.camacraft.camafy.compat.c2me.C2meChunkSaves;
import net.camacraft.camafy.compat.c2me.ChunkDraft;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.Set;

/**
 * C2ME's save of a chunk knows which chunk it writes, and what the game's own thread has written of it
 * ({@link C2meChunkSaves}, patch {@code c2me_chunk_saves}). By name.
 */
@Pseudo
@Mixin(targets = "com.ishland.c2me.threading.chunkio.common.AsyncSerializationManager$Scope", remap = false)
public abstract class C2meSaveChunkMixin implements C2meChunkSaves.Save {

    @Shadow(remap = false)
    @Final
    @Mutable
    public Set<BlockPos> blockEntityPositions;
    @Shadow(remap = false)
    @Final
    @Mutable
    public Map<BlockPos, BlockEntity> blockEntities;

    @Shadow(remap = false)
    @Final
    @Mutable
    public Map<BlockPos, CompoundTag> pendingBlockEntityNbtsPacked;

    @Shadow(remap = false)
    @Final
    @Mutable
    public Map<LightLayer, LayerLightEventListener> lighting;

    @Unique
    private ChunkAccess camafy$chunk;
    @Unique
    private ServerLevel camafy$level;
    @Unique
    @Nullable
    private ChunkDraft camafy$draft;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false, require = 0)
    private void camafy$note(ChunkAccess chunk, ServerLevel level, CallbackInfo ci) {
        camafy$chunk = chunk;
        camafy$level = level;
        C2meChunkSaves.Save before = C2meChunkSaves.noted(this);
        if (before == null) {
            camafy$draft = C2meChunkSaves.draft(this);
            return;
        }
        // an unfinished chunk was worked on since: what it has now counts, but for the light
        if (chunk instanceof LevelChunk) {
            blockEntityPositions = before.camafy$positions();
            blockEntities = before.camafy$blockEntities();
            pendingBlockEntityNbtsPacked = before.camafy$unmade();
            camafy$draft = before.camafy$draft();
        } else camafy$draft = C2meChunkSaves.draft(this);
        lighting = C2meChunkSaves.light(lighting, before.camafy$light());
    }

    @Inject(method = "open", at = @At("HEAD"), remap = false, require = 0)
    private void camafy$itsTurn(CallbackInfo ci) {
        if (camafy$chunk != null) C2meChunkSaves.opened(this);
    }

    @Override
    public ChunkAccess camafy$chunk() {
        return camafy$chunk;
    }

    @Override
    public ServerLevel camafy$level() {
        return camafy$level;
    }

    @Override
    @Nullable
    public ChunkDraft camafy$draft() {
        return camafy$draft;
    }

    @Override
    public Set<BlockPos> camafy$positions() {
        return blockEntityPositions;
    }

    @Override
    public Map<BlockPos, BlockEntity> camafy$blockEntities() {
        return blockEntities;
    }

    @Override
    public Map<BlockPos, CompoundTag> camafy$unmade() {
        return pendingBlockEntityNbtsPacked;
    }

    @Override
    public Map<LightLayer, LayerLightEventListener> camafy$light() {
        return lighting;
    }
}
