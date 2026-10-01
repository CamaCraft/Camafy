package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.CamafyConfig;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3d;
import org.joml.primitives.AABBi;
import org.valkyrienskies.core.api.physics.blockstates.LiquidState;
import org.valkyrienskies.mod.api.ValkyrienSkies;
import org.valkyrienskies.mod.api.events.RegisterBlockStateEvent;

/**
 * Pistons and Valkyrien Skies 2.4.11 ({@code valkyrienSkies.movingPistonsPassThrough}). A piston's head and the blocks
 * it moves are, for the two ticks of their stroke, {@code minecraft:moving_piston} blocks, whose real shape lives in
 * their block entity (where the head has got to). VS builds each block state's physics shape once, from the state
 * alone, and for a moving piston that is no shape at all, which VS takes for a full solid cube: the moment a piston
 * starts to extend, a whole solid block appears in the head's cell - inside the hull of the ship it pushes, or (a
 * ship's own piston) inside the wall it pushes against - and VS shoves the two apart at once, violently and in any
 * direction, before the head has moved at all. Pistons "phased through ships and pushed them out slowly", flung them,
 * spun them, and broke blocks.
 *
 * <p>Here a moving piston has no physics shape: through VS's own {@code registerBlockStateEvent} (its public API, no
 * mixin) every {@code moving_piston} state is registered as an empty liquid (no density, no drag), which neither
 * collides nor buoys. For its two ticks a stroke goes through ships, and what the piston really does to a ship is the
 * business of the mod that moves ships with pistons (FullStop); when the stroke ends the head and the pushed blocks
 * become ordinary blocks again, with their real shapes. VS builds its block table once per game, at the first world it
 * loads, so the setting takes effect at the next game start.</p>
 */
final class MovingPistonPhysics {
    private static boolean registered;

    private MovingPistonPhysics() {}

    /** Common setup, VS present: listens for VS's block-state registration (once). */
    static synchronized void register() {
        if (registered) return;
        registered = true;
        ValkyrienSkies.api().getRegisterBlockStateEvent().on(MovingPistonPhysics::onRegister);
    }

    private static void onRegister(RegisterBlockStateEvent event) {
        if (!CamafyConfig.movingPistonsPassThrough()) return;
        // the whole cell, holding nothing: no collision, no buoyancy, no drag
        LiquidState nothing = event.newLiquidStateBuilder()
                .boxShape(new AABBi(0, 0, 0, 15, 15, 15))
                .density(0.0)
                .dragCoefficient(0.0)
                .velocity(new Vector3d())
                .build();
        int states = 0;
        for (BlockState state : Blocks.MOVING_PISTON.getStateDefinition().getPossibleStates()) {
            event.register(state, nothing);
            states++;
        }
        net.camacraft.camafy.Camafy.LOGGER.info("[Camafy] Valkyrien Skies: moving pistons ({} block states) have no physics shape"
                + " for their two-tick stroke (valkyrienSkies.movingPistonsPassThrough)", states);
    }
}
