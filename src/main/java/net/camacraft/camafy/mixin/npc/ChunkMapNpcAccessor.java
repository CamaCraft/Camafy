package net.camacraft.camafy.mixin.npc;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Vanilla's entity tracking, to show a player NPC again under the same entity id ({@code NpcLooks.reshow}). */
@Mixin(ChunkMap.class)
public interface ChunkMapNpcAccessor {
    @Accessor("entityMap")
    Int2ObjectMap<?> camafy$trackedEntities();

    @Invoker("removeEntity")
    void camafy$untrack(Entity entity);

    @Invoker("addEntity")
    void camafy$track(Entity entity);
}
