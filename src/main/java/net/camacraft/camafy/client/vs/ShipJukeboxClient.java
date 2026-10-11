package net.camacraft.camafy.client.vs;

import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.compat.vs.ShipJukebox;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.mixin.client.LevelRendererRecordsAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.RecordItem;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * The client half of {@link ShipJukebox}: plays a disc resumed on a ship ({@link ShipRecordSound}, keyed by the
 * jukebox's shipyard position like any disc, so the "record stopped" for that position stops it), and stops a disc
 * whose block has gone without telling anyone (Valkyrien Skies emptying the cell of an assembled jukebox): every tick,
 * a disc playing where the block is loaded and air, or in a shipyard no ship holds any more, is stopped.
 */
public final class ShipJukeboxClient {
    /** A resume that came before its ship did: kept for {@link #PENDING_TICKS} ticks. */
    private record Pending(BlockPos pos, Item disc, long elapsedTicks, long receivedNanos, int[] age) {}

    private static final int PENDING_TICKS = 100;
    private static final List<Pending> PENDING = new ArrayList<>();

    /** Seconds into its disc the last resumed record started (for the harness). */
    public static volatile double lastResumedSeconds = -1.0;
    /** Discs stopped because their block had gone (for the harness). */
    public static volatile int staleStopped;
    /** Discs resumed on ships (for the harness). */
    public static volatile int resumed;

    private ShipJukeboxClient() {}

    public static void bootstrap(IEventBus forgeBus) {
        if (!ModPresence.isLoaded("valkyrienskies")) return;
        ShipJukebox.setClientSink(ShipJukeboxClient::resume);
        forgeBus.addListener(ShipJukeboxClient::onClientTick);
    }

    private static void resume(BlockPos pos, Item disc, long elapsedTicks) {
        PENDING.add(new Pending(pos, disc, elapsedTicks, System.nanoTime(), new int[1]));
        tryPending();
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            PENDING.clear();
            return;
        }
        if (!PENDING.isEmpty()) tryPending();
        if (ShipJukebox.enabled()) sweep(mc, mc.level);
    }

    private static void tryPending() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;
        Iterator<Pending> it = PENDING.iterator();
        while (it.hasNext()) {
            Pending p = it.next();
            ShipRef ship = Ships.managing(level, p.pos);
            if (ship != null && ship.exists()) {
                it.remove();
                double seconds = p.elapsedTicks / 20.0 + (System.nanoTime() - p.receivedNanos) / 1.0e9;
                play(mc, p.pos, (RecordItem) p.disc, ship.id(), seconds);
            } else if (++p.age[0] > PENDING_TICKS) {
                it.remove();
            }
        }
    }

    private static void play(Minecraft mc, BlockPos pos, RecordItem disc, long shipId, double seconds) {
        Map<BlockPos, SoundInstance> playing = ((LevelRendererRecordsAccessor) mc.levelRenderer).camafy$playingRecords();
        SoundInstance old = playing.remove(pos);
        if (old != null) mc.getSoundManager().stop(old);
        ShipRecordSound sound = new ShipRecordSound(disc.getSound(), pos, shipId, seconds);
        playing.put(pos.immutable(), sound);
        mc.getSoundManager().play(sound);
        resumed++;
    }

    /** Stops discs whose jukebox has gone without a "record stopped". */
    private static void sweep(Minecraft mc, ClientLevel level) {
        Map<BlockPos, SoundInstance> playing = ((LevelRendererRecordsAccessor) mc.levelRenderer).camafy$playingRecords();
        if (playing.isEmpty()) return;
        Iterator<Map.Entry<BlockPos, SoundInstance>> it = playing.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos, SoundInstance> e = it.next();
            BlockPos pos = e.getKey();
            boolean gone;
            if (Ships.inShipyard(level, pos)) {
                ShipRef ship = Ships.managing(level, pos);
                gone = ship == null || !ship.exists() || (level.hasChunkAt(pos) && level.getBlockState(pos).isAir());
            } else {
                gone = level.hasChunkAt(pos) && level.getBlockState(pos).isAir();
            }
            if (!gone) continue;
            mc.getSoundManager().stop(e.getValue());
            it.remove();
            staleStopped++;
        }
    }
}
