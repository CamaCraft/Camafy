package net.camacraft.camafy.client.vs;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

import javax.sound.sampled.AudioFormat;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * A disc playing in a jukebox on a Valkyrien Skies ship, resumed part-way through ({@code ShipJukebox}): it plays from
 * where the jukebox had got to (its stream read past that point before it starts, plus the time that took) and stays at
 * the jukebox as the ship moves. Played like vanilla's discs (records channel, volume 4, linear fall-off).
 */
final class ShipRecordSound extends AbstractTickableSoundInstance {
    private final long shipId;
    private final Vec3 centre;
    /** When the server's word left (System.nanoTime on arrival) and how far into the disc the jukebox was then. */
    private final long arrivedNanos;
    private final double offsetSeconds;

    ShipRecordSound(SoundEvent sound, BlockPos pos, long shipId, double offsetSeconds) {
        super(sound, SoundSource.RECORDS, SoundInstance.createUnseededRandom());
        this.shipId = shipId;
        this.centre = Vec3.atCenterOf(pos);
        this.arrivedNanos = System.nanoTime();
        this.offsetSeconds = Math.max(0.0, offsetSeconds);
        this.volume = 4.0F;
        this.pitch = 1.0F;
        this.attenuation = Attenuation.LINEAR;
        this.looping = false;
        this.delay = 0;
        this.relative = false;
        place();
    }

    @Override
    public void tick() {
        if (!place()) stop();
    }

    /** Puts the sound at the jukebox where the ship is now; false when the ship is gone. */
    private boolean place() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        ShipRef ship = ShipRef.of(mc.level, shipId);
        if (!ship.exists()) return false;
        Vec3 at = ship.toWorld(centre, ShipRef.Pose.TICK);
        if (at == null) return false;
        x = at.x;
        y = at.y;
        z = at.z;
        return true;
    }

    @Override
    public CompletableFuture<AudioStream> getStream(SoundBufferLibrary soundBuffers, Sound sound, boolean looping) {
        return soundBuffers.getStream(sound.getPath(), looping).thenApplyAsync(stream -> {
            try {
                skip(stream);
            } catch (IOException e) {
                throw new CompletionException(e);
            }
            return stream;
        }, Util.backgroundExecutor());
    }

    /** Reads the stream past the part already played (and the time since the server sent it, this included). */
    private void skip(AudioStream stream) throws IOException {
        AudioFormat format = stream.getFormat();
        double bytesPerSecond = format.getFrameRate() * format.getFrameSize();
        if (!(bytesPerSecond > 0.0)) return;
        // twice: the second pass covers the time the first one took
        for (int pass = 0; pass < 2; pass++) {
            double target = (offsetSeconds + (System.nanoTime() - arrivedNanos) / 1.0e9) * bytesPerSecond;
            long done = skippedBytes;
            while (done < target) {
                int want = (int) Math.min(16384, Math.max(format.getFrameSize(), target - done));
                java.nio.ByteBuffer read = stream.read(want);
                if (read == null || read.remaining() <= 0) return; // the disc has ended
                done += read.remaining();
            }
            skippedBytes = done;
        }
        ShipJukeboxClient.lastResumedSeconds = skippedBytes / bytesPerSecond;
        if (Camafy.LOGGER.isDebugEnabled()) {
            Camafy.LOGGER.debug("Camafy: a disc on ship {} resumed {} s in", shipId, String.format(java.util.Locale.ROOT, "%.1f", skippedBytes / bytesPerSecond));
        }
    }

    private long skippedBytes;

    long shipId() {
        return shipId;
    }
}
