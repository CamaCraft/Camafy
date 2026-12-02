package net.camacraft.camafy.compat.waystones;

import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Property;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Patch {@code generated_waystones} (0.1.139): a waystone a structure placed keeps to Waystones' own
 * {@code generatedWaystonesUnbreakable}. Waystones 14.1 counts a waystone as generated only by the origin in its block
 * state ({@code village}, {@code wilderness}, {@code dungeon}), which its own village pieces and wild waystones set; other
 * mods' structures leave it out (Towns and Towers' waystone pieces, Integrated Dungeons and Structures' towers, mines,
 * labyrinth and bazaar, Integrated Stronghold's fountain: {@code unknown}, or no origin at all), so those waystones were
 * anyone's to mine. A waystone nobody owns was not placed by a player (Waystones records the placer of every waystone
 * a player or a deployer puts down), so with the setting on the server refuses it to a player out of creative as
 * Waystones refuses a generated one. A client can't tell the owner (Waystones' list of known waystones reaches it
 * without one, and replaces what the block entity sent), so it judges by the origin in the block state of the lower
 * half: {@code unknown} (or none) is a structure's, a player's own waystone says {@code player}. The client then shows
 * no cracks where the server will refuse the break. Hooked at the return of {@code PlayerWaystoneManager.mayBreakWaystone}
 * ({@code mixin.waystonesgen.GeneratedWaystoneBreakMixin}); everything of Waystones is reached by name.
 * {@code -Dcamafy.generatedWaystones=false} leaves the mixin out.
 */
public final class GeneratedWaystones {
    public static final String PATCH = "generated_waystones";
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");
    private static volatile boolean broken;
    /** Set last by {@link #resolve}: once it is seen, the others are too. */
    private static volatile Method getWaystone;
    private static Method isValid, getOwnerUid, getActive;
    private static Field restrictions, unbreakable;

    private GeneratedWaystones() {}

    /** Whether Waystones' "yes, it may be broken" must be a no: an unowned waystone, the setting on, a player out of creative. */
    public static boolean refuse(Player player, BlockGetter level, BlockPos pos) {
        if (broken || player == null || player.getAbilities().instabuild || !Patches.isOn(PATCH)) return false;
        try {
            if (!resolve()) return false;
            if (!settingOn()) return false;
            if (level instanceof Level l && l.isClientSide()) return unknownOrigin(level, pos);
            BlockEntity be = level.getBlockEntity(pos);
            if (be == null || !getWaystone.getDeclaringClass().isInstance(be)) return false;
            Object waystone = getWaystone.invoke(be);
            if (waystone == null || !(Boolean) isValid.invoke(waystone)) return false;
            return getOwnerUid.invoke(waystone) == null;
        } catch (Throwable t) {
            broken = true;
            LogOnce.warn(LOGGER, "camafy-generated-waystones", "[Camafy] generated_waystones stands down: Waystones changed ({})", t.toString());
            return false;
        }
    }

    /** The client's judgement: the lower half's block state says no origin, or {@code unknown}. */
    private static boolean unknownOrigin(BlockGetter level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
            state = level.getBlockState(pos.below());
        }
        Property<?> origin = state.getBlock().getStateDefinition().getProperty("origin");
        if (origin == null) return false; // not a waystone of this Waystones
        Object value = state.getValue(origin);
        return value instanceof Enum<?> e && e.name().equals("UNKNOWN");
    }

    private static boolean settingOn() throws ReflectiveOperationException {
        Object config = getActive.invoke(null);
        if (config == null) return false;
        Object r = restrictions.get(config);
        return r != null && unbreakable.getBoolean(r);
    }

    private static boolean resolve() throws ReflectiveOperationException {
        if (getWaystone != null) return true;
        Class<?> be = Class.forName("net.blay09.mods.waystones.block.entity.WaystoneBlockEntityBase");
        Class<?> iWaystone = Class.forName("net.blay09.mods.waystones.api.IWaystone");
        Class<?> config = Class.forName("net.blay09.mods.waystones.config.WaystonesConfig");
        Method active = config.getMethod("getActive");
        Field r = active.getReturnType().getField("restrictions");
        Field u = r.getType().getField("generatedWaystonesUnbreakable");
        isValid = iWaystone.getMethod("isValid");
        getOwnerUid = iWaystone.getMethod("getOwnerUid");
        getActive = active;
        restrictions = r;
        unbreakable = u;
        getWaystone = be.getMethod("getWaystone");
        return true;
    }
}
