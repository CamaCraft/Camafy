package net.camacraft.camafy.compat.cataclysm;

import net.camacraft.camafy.patch.Patches;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * L_Ender's Cataclysm's poison dart traps hold fire where their darts could not fly (0.1.118, patch
 * {@code cataclysm_dart_traps}).
 *
 * <p>A Sandstone Poison Dart Trap ({@code Sandstone_Poison_Dart_Trap.tickGustmaker}, from the block's scheduled tick
 * and from a neighbour change) shoots a poison dart every 20 ticks while a redstone signal reaches it, the dart an arrow
 * that is discarded when it hits a block. The game runs a chunk's scheduled block ticks in every chunk at the block-ticking
 * level, but ticks entities only in the entity-ticking chunks inside it: the ring one chunk beyond a player's simulation
 * distance, and the outer ring of the spawn chunks, tick blocks and not entities. A powered trap there (Cataclysm's
 * structures hold them behind pressure plates and tripwires, and its pyramid stood in the spawn chunks of the owner's
 * server) fires a dart a second that is never ticked: it never flies, never lands, never despawns, and the darts pile up
 * where the trap points (11,641 of them in two sections on 2026-11-23; Leaky's count of one section rose from 151 to
 * 2,880 in a 70-minute session). When a player then comes near, the chunk ticks entities and every dart moves at once:
 * one server tick of 60 s, and the watchdog stopped the server.
 *
 * <p>{@link #holdFire}, asked at the head of {@code tickGustmaker}: in a chunk whose entities don't tick the trap
 * fires nothing, and its 20-tick cycle is kept (the block's tick scheduled again), so it fires as soon as its chunk ticks
 * entities. Elsewhere the trap is Cataclysm's own. Applied only with Cataclysm 3.x ({@code CamafyMixinPlugin});
 * {@code -Dcamafy.cataclysmDartTraps=false} keeps the mixin out.
 */
public final class DartTraps {
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");
    private static final int CYCLE_TICKS = 20;
    /** After the first hold's line (INFO, once per run) a summary goes to the debug log at most this often (0.1.122: the
     *  owner's server wrote a line a minute for traps in its spawn chunks' outer ring). */
    private static final long LOG_EVERY_NANOS = 3_600_000_000_000L;

    private static int held;
    private static boolean logged;
    private static long lastLogNanos;

    private DartTraps() {
    }

    /**
     * Whether the trap at {@code pos} must not fire now: its chunk's entities don't tick, so a dart would hang unticked
     * in the air for ever. The trap's cycle is kept going so it fires once the chunk ticks entities.
     */
    public static boolean holdFire(BlockState state, Level level, BlockPos pos) {
        if (!Patches.isOn("cataclysm_dart_traps")) return false;
        if (!(level instanceof ServerLevel server) || server.isPositionEntityTicking(pos)) return false;
        server.scheduleTick(pos, state.getBlock(), CYCLE_TICKS);
        held++;
        long now = System.nanoTime();
        if (!logged) {
            logged = true;
            lastLogNanos = now;
            LOGGER.info("[Camafy] a Cataclysm dart trap at {} in {} holds fire: its chunk's blocks tick but its entities don't, so a "
                    + "dart shot there would never fly or land. Further holds are counted and summarised in the debug log once an hour "
                    + "(patch cataclysm_dart_traps)", pos.toShortString(), server.dimension().location());
        } else if (now - lastLogNanos >= LOG_EVERY_NANOS) {
            lastLogNanos = now;
            LOGGER.debug("[Camafy] Cataclysm dart traps held fire {} times this run (last at {} in {}; patch cataclysm_dart_traps)",
                    held, pos.toShortString(), server.dimension().location());
        }
        return true;
    }

    /** How many shots were held this run (the harness reads it). */
    public static int held() {
        return held;
    }
}
