package net.camacraft.camafy.client.season.dh;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.interfaces.block.IDhApiBlockStateWrapper;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBlockColorOverrideEvent;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBlockStateWrapperCreatedEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiEventParam;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.fluids.FluidType;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The Distant Horizons half of {@link DhLiquidColors}: the only class here that names a DH type. Both handlers run on
 * DH's worker threads; the colour one up to millions of times a world, so it is a map lookup and a multiply.
 */
final class DhLiquidColorsImpl {
    /** Liquid block states put on the colour override, with the fluid's tint (opaque RGB). */
    private static final Map<BlockState, Integer> TINTS = new ConcurrentHashMap<>();

    private DhLiquidColorsImpl() {
    }

    static void bind() {
        DhApi.events.bind(DhApiBlockStateWrapperCreatedEvent.class, new Created());
        DhApi.events.bind(DhApiBlockColorOverrideEvent.class, new Colour());
    }

    static int tintOf(Object state) {
        Integer tint = state instanceof BlockState blockState ? TINTS.get(blockState) : null;
        return tint == null ? -1 : tint;
    }

    /** The fluid's own tint for a liquid block DH would leave in its texture's grey, or null for one it colours itself. */
    private static Integer tintFor(BlockState state) {
        if (!(state.getBlock() instanceof LiquidBlock)) return null;
        FluidState fluid = state.getFluidState();
        if (fluid.isEmpty()) return null;
        FluidType type = fluid.getFluidType();
        if (type == ForgeMod.WATER_TYPE.get() || type == ForgeMod.LAVA_TYPE.get()) return null;
        int argb = IClientFluidTypeExtensions.of(fluid).getTintColor();
        int rgb = argb & 0xFFFFFF;
        if (rgb == 0xFFFFFF) return null; // untinted: its texture holds its colour, which DH already reads
        if (blockColorsKnow(state)) return null; // DH tints it through BlockColors itself
        return rgb;
    }

    /**
     * Whether the game's {@code BlockColors} has a colour for this block: then DH tints its LODs already, and its colour is
     * left alone. A registered colour that can't answer without a level counts as one.
     */
    private static boolean blockColorsKnow(BlockState state) {
        try {
            return net.minecraft.client.Minecraft.getInstance().getBlockColors().getColor(state, null, null, 0) != -1;
        } catch (RuntimeException e) {
            return true;
        }
    }

    private static final class Created extends DhApiBlockStateWrapperCreatedEvent {
        @Override
        public void blockStateWrapperCreated(DhApiEventParam<EventParam> event) {
            try {
                IDhApiBlockStateWrapper wrapper = event.value.getBlockStateWrapper();
                if (wrapper == null || !wrapper.isLiquid()) return;
                if (!(wrapper.getWrappedMcObject() instanceof BlockState state)) return;
                Integer tint = tintFor(state);
                if (tint == null) return;
                TINTS.put(state, tint);
                event.value.setAllowApiColorOverride(true);
                DhLiquidColors.LIQUIDS.increment();
            } catch (RuntimeException | LinkageError ignored) {
                // a liquid whose fluid type can't be read keeps DH's colour
            }
        }
    }

    private static final class Colour extends DhApiBlockColorOverrideEvent {
        @Override
        public void onBlockColorOverridden(DhApiEventParam<EventParam> event) {
            EventParam param = event.value;
            IDhApiBlockStateWrapper wrapper = param.getBlockStateWrapper();
            if (wrapper == null || !(wrapper.getWrappedMcObject() instanceof BlockState state)) return;
            Integer tint = TINTS.get(state);
            if (tint == null) return;
            // only liquids BlockColors has no colour for are here, so DH's colour is its untinted base colour
            int base = param.getColorAsInt();
            int t = tint;
            int r = (((base >> 16) & 0xFF) * ((t >> 16) & 0xFF)) / 255;
            int g = (((base >> 8) & 0xFF) * ((t >> 8) & 0xFF)) / 255;
            int b = ((base & 0xFF) * (t & 0xFF)) / 255;
            param.setColor((base >>> 24) & 0xFF, r, g, b);
            DhLiquidColors.RECOLOURED.increment();
        }
    }
}
