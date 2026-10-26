package net.camacraft.camafy.mixin.genesis;

import net.camacraft.camafy.compat.genesis.GenesisTravelMotion;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniondc;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Map;

/**
 * Where VS Genesis 0.7 puts the entities it carries with a ship ({@code EntityCollector.collect}): their offsets from the
 * ship's arrival scaled as the ship is ({@link GenesisTravelMotion#scaleEntityOffsets}). Plain Mixin, by name; only with
 * Genesis 0.7.x.
 */
@Pseudo
@Mixin(targets = "shipwrights.genesis.teleportation.impl.EntityCollector", remap = false)
public abstract class GenesisEntityCollectMixin {

    @Inject(method = "collect(Ljava/util/List;Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;Lorg/joml/Quaterniondc;)Ljava/util/Map;",
            at = @At("RETURN"), remap = false, require = 0)
    private void camafy$scaleOffsets(List<?> ships, Vector3dc origin, Vector3dc newPos, Quaterniondc rotation,
                                     CallbackInfoReturnable<Map<Entity, Vec3>> cir) {
        GenesisTravelMotion.scaleEntityOffsets(cir.getReturnValue(), newPos);
    }
}
