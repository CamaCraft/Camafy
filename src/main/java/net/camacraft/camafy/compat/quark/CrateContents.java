package net.camacraft.camafy.compat.quark;

import net.minecraft.world.level.block.entity.BlockEntity;

/** The storage of a Quark crate that knows which crate it is in ({@code mixin.quark.CrateContentsMixin}). */
public interface CrateContents {

    void camafy$belongsTo(BlockEntity crate);
}
