package net.camacraft.camafy.data;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.Vec3;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/** NBT for the shapes mods keep writing by hand. */
public final class NbtCodecs {
    private NbtCodecs() {}

    /** A set of positions as one compact long array. */
    public static LongArrayTag writePositions(Collection<BlockPos> positions) {
        long[] packed = new long[positions.size()];
        int i = 0;
        for (BlockPos pos : positions) packed[i++] = pos.asLong();
        return new LongArrayTag(packed);
    }

    public static Set<BlockPos> readPositions(CompoundTag tag, String key) {
        Set<BlockPos> out = new HashSet<>();
        if (!tag.contains(key, Tag.TAG_LONG_ARRAY)) return out;
        for (long packed : tag.getLongArray(key)) out.add(BlockPos.of(packed));
        return out;
    }

    public static CompoundTag writeVec3(Vec3 v) {
        CompoundTag tag = new CompoundTag();
        tag.putDouble("x", v.x);
        tag.putDouble("y", v.y);
        tag.putDouble("z", v.z);
        return tag;
    }

    public static Vec3 readVec3(CompoundTag tag) {
        return new Vec3(tag.getDouble("x"), tag.getDouble("y"), tag.getDouble("z"));
    }
}
