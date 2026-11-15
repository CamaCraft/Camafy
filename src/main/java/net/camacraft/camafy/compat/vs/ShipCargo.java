package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.Camafy;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * What other mods keep about a ship's blocks beside the blocks themselves, carried through {@link ShipSchematics}: a
 * schematic holds blocks, block entities and entities, and anything a mod stores by position elsewhere (in a chunk's
 * own data, in a saved-data file) was left behind when a ship was copied and put back as new blocks at new positions.
 * A mod registers a {@link Carrier}; a copy asks it for each ship's data while the ship still stands, the answer
 * travels inside the copy's bytes, and a paste hands it back for the new ship once all its blocks are set.
 *
 * <p>The data rides behind VMod's bytes ({@link #attach}); {@code ShipSchematics} takes it off before VMod reads them
 * ({@link #strip}), so a schematic with cargo is read by this and later versions of Camafy, and one without cargo is
 * byte for byte VMod's own. Since 0.1.92.
 */
public final class ShipCargo {
    /**
     * A mod's data about ship blocks.
     */
    public interface Carrier {
        /** The key the data is kept under: the mod's id. */
        String id();

        /**
         * The data for one ship that is about to be copied, or null for none. The box is the ship's blocks in the
         * shipyard, both corners included. Server thread; the ship's chunks are loaded.
         */
        @Nullable
        CompoundTag copy(ServerLevel level, long shipId, BlockPos min, BlockPos max);

        /**
         * The same ship has been pasted as a new one: its blocks stand in the given box, in the same arrangement
         * (the box of the copy moved, never turned) unless the paste lost blocks, so a carrier checks what it finds.
         */
        void paste(ServerLevel level, long shipId, BlockPos min, BlockPos max, CompoundTag data);
    }

    private static final List<Carrier> CARRIERS = new CopyOnWriteArrayList<>();
    private static final byte[] MAGIC = "CAMAFYCARGO1".getBytes(StandardCharsets.US_ASCII);

    private ShipCargo() {}

    /** Registers a carrier (once, at mod setup). */
    public static void register(Carrier carrier) {
        CARRIERS.add(carrier);
    }

    public static boolean any() {
        return !CARRIERS.isEmpty();
    }

    /** Asks every carrier for the ship's data: one compound per carrier id that answered, or null when none did. */
    @Nullable
    public static CompoundTag copy(ServerLevel level, long shipId, BlockPos min, BlockPos max) {
        CompoundTag all = null;
        for (Carrier carrier : CARRIERS) {
            try {
                CompoundTag data = carrier.copy(level, shipId, min, max);
                if (data == null || data.isEmpty()) continue;
                if (all == null) all = new CompoundTag();
                all.put(carrier.id(), data);
            } catch (RuntimeException e) {
                Camafy.LOGGER.warn("[Camafy] ship cargo: {} failed copying ship {}: {}", carrier.id(), shipId, e.toString());
            }
        }
        return all;
    }

    /** Hands a pasted ship's data back to the carriers it came from. */
    public static void paste(ServerLevel level, long shipId, BlockPos min, BlockPos max, @Nullable CompoundTag all) {
        if (all == null) return;
        for (Carrier carrier : CARRIERS) {
            if (!all.contains(carrier.id(), Tag.TAG_COMPOUND)) continue;
            try {
                carrier.paste(level, shipId, min, max, all.getCompound(carrier.id()));
            } catch (RuntimeException e) {
                Camafy.LOGGER.warn("[Camafy] ship cargo: {} failed on pasted ship {}: {}", carrier.id(), shipId, e.toString());
            }
        }
    }

    /**
     * The schematic's bytes with the ships' cargo behind them (one entry per ship, in the schematic's order; null
     * or empty entries for ships without). The bytes themselves when there is nothing to carry.
     */
    public static byte[] attach(byte[] bytes, List<CompoundTag> perShip) {
        boolean some = false;
        ListTag list = new ListTag();
        for (CompoundTag one : perShip) {
            list.add(one == null ? new CompoundTag() : one);
            some |= one != null && !one.isEmpty();
        }
        if (!some) return bytes;
        try {
            CompoundTag root = new CompoundTag();
            root.put("ships", list);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            NbtIo.writeCompressed(root, out);
            byte[] cargo = out.toByteArray();
            return ByteBuffer.allocate(bytes.length + cargo.length + 4 + MAGIC.length)
                    .put(bytes).put(cargo).putInt(cargo.length).put(MAGIC).array();
        } catch (IOException e) {
            Camafy.LOGGER.warn("[Camafy] ship cargo could not be written: {}", e.toString());
            return bytes;
        }
    }

    private static int cargoLength(byte[] bytes) {
        int tail = MAGIC.length + 4;
        if (bytes == null || bytes.length < tail) return -1;
        for (int i = 0; i < MAGIC.length; i++) {
            if (bytes[bytes.length - MAGIC.length + i] != MAGIC[i]) return -1;
        }
        int length = ByteBuffer.wrap(bytes, bytes.length - tail, 4).getInt();
        return length < 0 || length > bytes.length - tail ? -1 : length;
    }

    /** VMod's own bytes: what {@link #attach} was given. */
    public static byte[] strip(byte[] bytes) {
        int length = cargoLength(bytes);
        return length < 0 ? bytes : Arrays.copyOf(bytes, bytes.length - length - 4 - MAGIC.length);
    }

    /** The cargo behind a schematic's bytes: one compound per ship in the schematic's order, or null without any. */
    @Nullable
    public static ListTag cargo(byte[] bytes) {
        int length = cargoLength(bytes);
        if (length < 0) return null;
        try {
            int from = bytes.length - MAGIC.length - 4 - length;
            CompoundTag root = NbtIo.readCompressed(new ByteArrayInputStream(bytes, from, length));
            return root.getList("ships", Tag.TAG_COMPOUND);
        } catch (IOException | RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] ship cargo could not be read: {}", e.toString());
            return null;
        }
    }
}
