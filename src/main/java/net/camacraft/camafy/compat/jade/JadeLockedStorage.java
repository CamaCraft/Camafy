package net.camacraft.camafy.compat.jade;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraftforge.fml.ModList;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Jade shows nothing of what a locked container holds (0.1.134, patch {@code jade_locked_storage}). Jade's tooltip lists
 * a chest's, barrel's or shulker box's items (and a furnace's, a brewing stand's, a lectern's book, a jukebox's disc)
 * from data its server sends for the block looked at; a chest Locks Reforged keeps locked showed its whole inventory to
 * anyone who looked at it, so a lock hid nothing. The server now gives Jade none of it while the block is locked against
 * the player who asks: Jade's item list ({@code ItemStorageProvider.putData}) is replaced by Jade's own "Inventory is
 * locked" line (the {@code Locked} flag it sets for a vanilla lock code), and the block providers that show an item
 * ({@code FurnaceProvider}, {@code BrewingStandProvider}, {@code ChiseledBookshelfProvider}, {@code JukeboxProvider},
 * {@code LecternProvider}) send nothing. Held on the server, so a client can't ask around it.
 *
 * <p><b>Locked</b> is Locks Reforged's own answer, {@code LocksUtil.lockedAgainst(level, pos, player)}: a lock on the
 * block that is shut, unless the player owns it through its Awareness enchantment. A double chest counts as locked when
 * either half is. A container on a Valkyrien Skies ship is asked at its own block, in the shipyard, where Locks keeps the
 * locks put on ship blocks. As Jade does for a vanilla lock code, creative and spectator players still see the contents.
 * Opened, the lock lets Jade show everything again at the next look.
 *
 * <p>Jade 11 by name ({@code mixin.jade}, plain Mixin, {@code @Pseudo}) and Locks Reforged by name; nothing here is
 * needed to compile. Without Locks nothing is ever held. {@code -Dcamafy.jadeLockedStorage=false} keeps the mixins out.
 */
public final class JadeLockedStorage {
    public static final String PATCH = "jade_locked_storage";
    private static final AtomicLong HELD = new AtomicLong();
    private static volatile boolean resolved;
    private static MethodHandle lockedAgainst;
    private static Method getTarget, getPlayer, getServerData;
    private static volatile boolean failed;

    private JadeLockedStorage() {}

    /**
     * Jade's {@code ItemStorageProvider.putData(Accessor)}: true when the target is a container locked against the asking
     * player, the server data then holding Jade's {@code Locked} flag and no items, and Jade's own collection skipped.
     */
    public static boolean holdItems(Object accessor) {
        BlockEntity be = lockedTarget(accessor);
        if (be == null) return false;
        CompoundTag data = serverData(accessor);
        if (data != null) {
            data.remove("JadeItemStorage");
            data.remove("JadeItemStorageUid");
            data.putBoolean("Locked", true);
        }
        HELD.incrementAndGet();
        return true;
    }

    /** A Jade block provider's {@code appendServerData(tag, BlockAccessor)}: true when it must send nothing for this block. */
    public static boolean holdBlockData(Object accessor) {
        if (lockedTarget(accessor) == null) return false;
        HELD.incrementAndGet();
        return true;
    }

    /** How many of Jade's requests were answered without contents since the server started (tests, {@code /camafy patches}). */
    public static long held() {
        return HELD.get();
    }

    /** The accessor's block entity when it is locked against its player (not creative, not spectator), else null. */
    private static BlockEntity lockedTarget(Object accessor) {
        if (accessor == null || failed || !Patches.isOn(PATCH)) return null;
        if (!resolve(accessor)) return null;
        Object target;
        Object player;
        try {
            target = getTarget.invoke(accessor);
            player = getPlayer.invoke(accessor);
        } catch (ReflectiveOperationException | RuntimeException e) {
            fail("Jade's accessor couldn't be read", e);
            return null;
        }
        if (!(target instanceof BlockEntity be) || !(player instanceof ServerPlayer sp)) return null;
        if (sp.isCreative() || sp.isSpectator()) return null;
        Level level = be.getLevel();
        if (level == null) return null;
        return locked(level, be.getBlockPos(), be.getBlockState(), sp) ? be : null;
    }

    /** The block, or the other half of its double chest, is locked against the player. */
    private static boolean locked(Level level, BlockPos pos, BlockState state, Player player) {
        if (lockedAt(level, pos, player)) return true;
        if (state.getBlock() instanceof ChestBlock && state.hasProperty(ChestBlock.TYPE) && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            BlockPos other = pos.relative(ChestBlock.getConnectedDirection(state));
            return level.isLoaded(other) && lockedAt(level, other, player);
        }
        return false;
    }

    private static boolean lockedAt(Level level, BlockPos pos, Player player) {
        MethodHandle h = lockedAgainst;
        if (h == null) return false;
        try {
            return (boolean) h.invokeExact(level, pos, player);
        } catch (Throwable e) {
            fail("Locks Reforged's lock check failed", e);
            return false;
        }
    }

    private static CompoundTag serverData(Object accessor) {
        try {
            Object o = getServerData.invoke(accessor);
            return o instanceof CompoundTag t ? t : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            fail("Jade's server data couldn't be read", e);
            return null;
        }
    }

    private static boolean resolve(Object accessor) {
        if (resolved) return lockedAgainst != null && getTarget != null;
        synchronized (JadeLockedStorage.class) {
            if (resolved) return lockedAgainst != null && getTarget != null;
            try {
                ModList mods = ModList.get();
                if (mods != null && mods.isLoaded("locks")) {
                    Class<?> util = Class.forName("melonslise.locks.common.util.LocksUtil", true, JadeLockedStorage.class.getClassLoader());
                    lockedAgainst = MethodHandles.publicLookup().findStatic(util, "lockedAgainst",
                            MethodType.methodType(boolean.class, Level.class, BlockPos.class, Player.class));
                    Class<?> api = Class.forName("snownee.jade.api.Accessor", true, accessor.getClass().getClassLoader());
                    getTarget = api.getMethod("getTarget");
                    getPlayer = api.getMethod("getPlayer");
                    getServerData = api.getMethod("getServerData");
                    Camafy.LOGGER.info("[Camafy] jade_locked_storage: Jade shows nothing of what a container Locks Reforged keeps locked holds");
                }
            } catch (Throwable e) {
                Camafy.LOGGER.warn("[Camafy] jade_locked_storage: Locks Reforged's or Jade's methods weren't found; Jade shows locked containers' contents: {}", e.toString());
                lockedAgainst = null;
                getTarget = null;
            }
            resolved = true;
            return lockedAgainst != null && getTarget != null;
        }
    }

    private static void fail(String what, Throwable e) {
        if (failed) return;
        failed = true;
        Camafy.LOGGER.warn("[Camafy] jade_locked_storage: {}; Jade shows locked containers' contents from now on: {}", what, e.toString());
    }
}
