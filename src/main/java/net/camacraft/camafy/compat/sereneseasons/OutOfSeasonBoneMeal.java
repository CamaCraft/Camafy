package net.camacraft.camafy.compat.sereneseasons;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * Bone meal that Serene Seasons swallows says why (0.1.162, patch {@code out_of_season_bone_meal}). On a crop out of its
 * season Serene Seasons cancels the click and uses the bone meal up, five times in six with its
 * {@code out_of_season_crop_behavior = 0}, and tells the player nothing: a farm in winter looked like land where bone
 * meal does not work. The player now reads in the action bar that the crop is out of season, in which seasons it grows
 * and that glass above it helps (Serene Seasons' greenhouse: any glass up to sixteen blocks over the crop).
 *
 * <p>Nothing about the crops changes. The line comes only when Serene Seasons refused the use: the last listener of the
 * click reads a cancelled event with the result Serene Seasons gives (a claim's refusal leaves another one, and comes
 * before Serene Seasons hears of the click at all), and asks Serene Seasons itself whether the crop is fertile there.
 * Server thread; by method handles, and off with one warning where a build has no such method.
 */
public final class OutOfSeasonBoneMeal {
    public static final String PATCH = "out_of_season_bone_meal";
    private static final String[] SEASONS = {"spring", "summer", "autumn", "winter"};
    private static final List<TagKey<Block>> CROPS = new ArrayList<>();
    private static final TagKey<Biome> INFERTILE = TagKey.create(Registries.BIOME, new ResourceLocation("sereneseasons", "infertile_biomes"));
    private static final TagKey<Biome> TROPICAL = TagKey.create(Registries.BIOME, new ResourceLocation("sereneseasons", "tropical_biomes"));

    private static MethodHandle isCrop, isCropFertile;
    private static Field fertility, behavior;
    private static boolean broken;
    /** The click with bone meal now being handled: Serene Seasons may take the last one out of the hand, which then reads empty. */
    private static PlayerInteractEvent.RightClickBlock click;

    static {
        for (String season : SEASONS) CROPS.add(TagKey.create(Registries.BLOCK, new ResourceLocation("sereneseasons", season + "_crops")));
    }

    private OutOfSeasonBoneMeal() {
    }

    public static void init(IEventBus forge) {
        if (!ModList.get().isLoaded("sereneseasons") || !Patches.isOn(PATCH)) return;
        try {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            Class<?> mod = Class.forName("sereneseasons.init.ModFertility");
            isCrop = lookup.findStatic(mod, "isCrop", MethodType.methodType(boolean.class, BlockState.class));
            isCropFertile = lookup.findStatic(mod, "isCropFertile", MethodType.methodType(boolean.class, String.class, Level.class, BlockPos.class));
            fertility = Class.forName("sereneseasons.init.ModConfig").getField("fertility");
            behavior = fertility.getType().getField("outOfSeasonCropBehavior");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Camafy.LOGGER.warn("[Camafy] Serene Seasons' crop rules couldn't be reached ({}): bone meal on a crop out of season fails without a word", e.toString());
            return;
        }
        forge.addListener(EventPriority.HIGHEST, false, PlayerInteractEvent.RightClickBlock.class, event -> {
            if (!event.getLevel().isClientSide()) click = event.getItemStack().is(Items.BONE_MEAL) ? event : null;
        });
        // last, and with the refused clicks: Serene Seasons cancels at the normal priority
        forge.addListener(EventPriority.LOWEST, true, PlayerInteractEvent.RightClickBlock.class, OutOfSeasonBoneMeal::onUse);
    }

    private static void onUse(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().isClientSide() || event != click) return;
        click = null;
        if (broken || !event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer) return;
        try {
            int how = behavior.getInt(fertility.get(null));
            // what Serene Seasons answers: "can't grow" (1) fails the use, the other two take the bone meal
            if (event.getCancellationResult() != (how == 1 ? InteractionResult.FAIL : InteractionResult.SUCCESS)) return;
            Level level = event.getLevel();
            BlockPos pos = event.getPos();
            BlockState crop = level.getBlockState(pos);
            if (!(boolean) isCrop.invoke(crop)) return;
            ResourceLocation id = BuiltInRegistries.BLOCK.getKey(crop.getBlock());
            if ((boolean) isCropFertile.invoke(id.toString(), level, pos)) return;
            player.displayClientMessage(line(level, pos, crop), true);
        } catch (Throwable t) {
            broken = true;
            Camafy.LOGGER.warn("[Camafy] Serene Seasons' crop rules failed: bone meal on a crop out of season fails without a word from now on", t);
        }
    }

    /** What the player reads, short enough for the action bar at a large GUI scale: the biome where that is the cause, else when the crop grows. */
    private static Component line(Level level, BlockPos pos, BlockState crop) {
        var biome = level.getBiome(pos);
        MutableComponent text;
        if (biome.is(INFERTILE)) {
            text = Component.translatableWithFallback("camafy.season.bone_meal.infertile", "Crops grow poorly in this biome, except under glass.");
        } else if (biome.is(TROPICAL)) {
            text = Component.translatableWithFallback("camafy.season.bone_meal.tropical", "This grows poorly in a tropical biome, except under glass.");
        } else {
            text = Component.translatableWithFallback("camafy.season.bone_meal", "Out of season: this grows in %s, or under glass.", grows(crop));
        }
        return text.withStyle(ChatFormatting.YELLOW);
    }

    /** "spring and summer", "autumn": the seasons whose crop tag holds the block. */
    private static Component grows(BlockState crop) {
        MutableComponent all = Component.empty();
        List<String> in = new ArrayList<>();
        for (int i = 0; i < SEASONS.length; i++) if (crop.is(CROPS.get(i))) in.add(SEASONS[i]);
        if (in.isEmpty()) return Component.translatableWithFallback("camafy.season.bone_meal.another", "another season");
        for (int i = 0; i < in.size(); i++) {
            if (i > 0) all.append(i == in.size() - 1 ? Component.translatableWithFallback("camafy.season.bone_meal.and", " and ") : Component.literal(", "));
            all.append(Component.translatableWithFallback("camafy.season.name." + in.get(i), in.get(i)));
        }
        return all;
    }
}
