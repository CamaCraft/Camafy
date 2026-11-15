package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.compat.SoftDep;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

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
     * The most block positions the boxes of a vehicle's ships may hold for a copy read at once
     * ({@link CopyOptions#atOnce()}): every position is looked at within one server tick, and 16 million of them is
     * about what a tick can take without the server being seen to stall. Since 0.1.91.
     */
    long MAX_AT_ONCE_CELLS = 1L << 24;

    /**
     * How a copy is made. Since 0.1.91.
     *
     * @param atOnce   every block, block entity and entity is read within one server tick, and {@code done} runs in
     *                 that same tick before anything in the world ticks again. A caller that takes the vehicle out of
     *                 the world in {@code done} ({@link #remove}) has then moved it as one step: no hopper, machine
     *                 or minecart runs between the reading of one container and the next, or between the copy and the
     *                 removal, so nothing can be in the copy twice, or in the copy and still in the world. A vehicle
     *                 whose ships' boxes hold more than {@link #MAX_AT_ONCE_CELLS} positions is not copied this way:
     *                 {@code copy} answers false. Off, VMod reads a few chunks a tick, as its toolgun does.
     * @param entities which of the entities VMod finds in the ships' boxes go into the copy (and out of the world
     *                 with {@link #remove}); the others stay where they are. Null: all of them, as VMod's toolgun
     *                 takes them. Asked on the server thread once VMod has read them; an entity seated on another is
     *                 part of that one and is not asked about.
     */
    record CopyOptions(boolean atOnce, @Nullable Predicate<Entity> entities) {
        /** VMod's own way: over several ticks, with every entity in the boxes. */
        public static final CopyOptions DEFAULT = new CopyOptions(false, null);
    }

    /**
     * Copies the ship and the ships VMod copies with it, over as many ticks as VMod takes; {@code done} runs on the server
     * thread with the copy, or with null when the copy failed. False when it couldn't start.
     */
    default boolean copy(ServerLevel level, ServerPlayer actor, long shipId, Consumer<Copy> done) {
        return copy(level, actor, shipId, CopyOptions.DEFAULT, done);
    }

    /**
     * {@link #copy(ServerLevel, ServerPlayer, long, Consumer)} made the way {@code options} say. False when it couldn't
     * start, which for a copy at once includes a vehicle too large for one tick. Since 0.1.91.
     */
    boolean copy(ServerLevel level, ServerPlayer actor, long shipId, CopyOptions options, Consumer<Copy> done);

    /**
     * Whether the ship and the ships joined to it are small enough to be copied at once
     * ({@link #MAX_AT_ONCE_CELLS}). Since 0.1.91.
     */
    boolean fitsAtOnce(ServerLevel level, long shipId);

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
