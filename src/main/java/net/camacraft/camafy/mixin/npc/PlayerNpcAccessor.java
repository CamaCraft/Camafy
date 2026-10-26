package net.camacraft.camafy.mixin.npc;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A player's skin layers field (player NPCs show every layer). */
@Mixin(Player.class)
public interface PlayerNpcAccessor {
    @Accessor("DATA_PLAYER_MODE_CUSTOMISATION")
    static EntityDataAccessor<Byte> camafy$skinLayers() {
        throw new AssertionError();
    }
}
