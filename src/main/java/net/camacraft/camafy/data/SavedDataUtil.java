package net.camacraft.camafy.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.function.Function;
import java.util.function.Supplier;

/** {@link SavedData} access without repeating the {@code computeIfAbsent} dance. */
public final class SavedDataUtil {
    private SavedDataUtil() {}

    /** Per-dimension data, stored with {@code level}. */
    public static <T extends SavedData> T get(ServerLevel level, String name, Function<CompoundTag, T> load, Supplier<T> create) {
        return level.getDataStorage().computeIfAbsent(load, create, name);
    }

    /** World-wide data, stored with the overworld. */
    public static <T extends SavedData> T getGlobal(MinecraftServer server, String name, Function<CompoundTag, T> load, Supplier<T> create) {
        return get(server.overworld(), name, load, create);
    }
}
