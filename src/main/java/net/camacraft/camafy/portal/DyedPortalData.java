package net.camacraft.camafy.portal;

import it.unimi.dsi.fastutil.longs.Long2ByteMap;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import net.minecraft.nbt.ByteArrayTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * The dyed nether portal blocks of one dimension ({@code camafy_dyed_portals}): a block position and the id of the
 * dye ({@code DyeColor.getId()}) for every block of a dyed portal. Undyed portals have no entry. Server thread only.
 *
 * @since 0.1.128
 */
final class DyedPortalData extends SavedData {
    static final String NAME = "camafy_dyed_portals";

    final Long2ByteOpenHashMap dyes = new Long2ByteOpenHashMap();

    DyedPortalData() {
        dyes.defaultReturnValue((byte) -1);
    }

    boolean isEmpty() {
        return dyes.isEmpty();
    }

    int dyeAt(long pos) {
        return dyes.get(pos);
    }

    /** True when the position took a colour it did not have. */
    boolean put(long pos, int dye) {
        byte b = (byte) dye;
        byte before = dyes.put(pos, b);
        if (before == b) return false;
        setDirty();
        return true;
    }

    boolean remove(long pos) {
        if (dyes.remove(pos) < 0) return false;
        setDirty();
        return true;
    }

    static DyedPortalData load(CompoundTag tag) {
        DyedPortalData data = new DyedPortalData();
        long[] positions = tag.getLongArray("positions");
        byte[] dyes = tag.getByteArray("dyes");
        int n = Math.min(positions.length, dyes.length);
        for (int i = 0; i < n; i++) {
            if (dyes[i] >= 0 && dyes[i] < 16) data.dyes.put(positions[i], dyes[i]);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        long[] positions = new long[dyes.size()];
        byte[] colours = new byte[dyes.size()];
        int i = 0;
        for (Long2ByteMap.Entry e : dyes.long2ByteEntrySet()) {
            positions[i] = e.getLongKey();
            colours[i] = e.getByteValue();
            i++;
        }
        tag.put("positions", new LongArrayTag(positions));
        tag.put("dyes", new ByteArrayTag(colours));
        return tag;
    }
}
