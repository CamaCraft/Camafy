package net.camacraft.camafy.compat.petrolpark;

import com.bawnorton.mixinsquared.api.MixinCanceller;

import java.util.List;

/**
 * Leaves Petrolpark's Library's JEI mixin out where it no longer fits JEI ({@link PetrolparkJei}, patch
 * {@code petrolpark_jei_plugin}). Registered in {@code META-INF/services/com.bawnorton.mixinsquared.api.MixinCanceller};
 * MixinSquared (nested by Gravity Unbound and others) loads it, and without MixinSquared it never loads.
 *
 * @since 0.1.145
 */
public final class PetrolparkJeiCanceller implements MixinCanceller {
    @Override
    public boolean shouldCancel(List<String> targetClassNames, String mixinClassName) {
        return PetrolparkJei.MIXIN.equals(mixinClassName) && PetrolparkJei.repairs();
    }
}
