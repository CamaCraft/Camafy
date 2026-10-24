package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.compat.SoftDep;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Valkyrien Skies ships as VMod 1.9 ship schematics ({@code .vschem}, the bytes VMod's toolgun saves), for mods that
 * take ships out of the world and put them back (Valkyrien Garages' garage): a schematic holds a ship and every ship
 * VMod finds joined to it, their blocks, block entities (chests keep their contents), the entities on them and what VS
 * and its addons attach to ships (Clockwork's bearings, Trackwork's tracks). {@link #get()} is null without VS and
 * VMod 1.9.x; the implementation ({@code impl.VmodShipSchematics}) is the only place VMod's server classes are named.
 * Server thread only. Since 0.1.44.
 */
public interface ShipSchematics {
    /** A copied vehicle, not yet removed from the world. */
    record Copy(byte[] bytes, long[] shipIds, int blocks, Vec3 halfExtents, List<UUID> entities) {}

    /** What a stored schematic holds (read from its bytes). */
    record Info(long[] shipIds, int blocks, Vec3 halfExtents) {}

    /**
     * Copies the ship and the ships VMod copies with it, over as many ticks as VMod takes; {@code done} runs on the server
     * thread with the copy, or with null when the copy failed. False when it couldn't start.
     */
    boolean copy(ServerLevel level, ServerPlayer actor, long shipId, Consumer<Copy> done);

    /**
     * Takes a copied vehicle out of the world: each ship's block entities are dropped first (so no chest spills what
     * the copy holds), then its blocks, then the entities the copy took along, then the ships themselves.
     */
    void remove(ServerLevel level, Copy copy);

    /** Reads a schematic's ships and size, null when the bytes aren't one. */
    @Nullable
    Info read(byte[] bytes);

    /**
     * Pastes a schematic with its box's bottom centre at {@code ground}, turned {@code yawRadians} about the vertical, over
     * as many ticks as VMod takes; {@code done} runs on the server thread with the new ships' ids in the schematic's
     * order, or with null when it failed. False when it couldn't start.
     */
    boolean paste(ServerLevel level, ServerPlayer actor, byte[] bytes, Vec3 ground, double yawRadians, Consumer<long[]> done);

    /** VS and VMod 1.9.x present and the implementation linked; null otherwise. */
    @Nullable
    static ShipSchematics get() {
        return Holder.SCHEMATICS;
    }

    final class Holder {
        private Holder() {}

        static final ShipSchematics SCHEMATICS = vmod19()
                ? SoftDep.load("valkyrienskies", "net.camacraft.camafy.compat.vs.impl.VmodShipSchematics", ShipSchematics.class, null)
                : null;

        private static boolean vmod19() {
            return ModPresence.isLoaded("the_vmod") && ModPresence.version("the_vmod").startsWith("1.9.");
        }
    }
}
