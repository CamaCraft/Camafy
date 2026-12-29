package net.camacraft.camafy.mixin.vs;

import net.camacraft.camafy.compat.vs.ReachAboard;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** What a player picks up or bumps into is looked for where it stands on its ship ({@link ReachAboard#touching}). */
@Mixin(Player.class)
public abstract class PlayerTouchAboardMixin {
    @ModifyArg(method = "aiStep", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private AABB camafy$whereItStandsOnTheShip(AABB box) {
        return ReachAboard.touching((Player) (Object) this, box);
    }
}
