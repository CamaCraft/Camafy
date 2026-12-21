package net.camacraft.camafy.compat.thirst.purity;

import net.camacraft.camafy.compat.thirst.Thirst;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * The Aether's Skyroot bucket with Thirst Was Taken (patch {@code thirst_skyroot_bucket}): the water it scoops keeps
 * the purity of where it was scooped, as a vanilla bucket's does. Two halves: the mixin
 * {@code mixin.thirst.SkyrootBucketPurityMixin} calls {@link #beforeUse} and {@link #stamp} round the bucket's own
 * use, and the Skyroot water bucket is named to Thirst Was Taken as one of its water containers through the mod's own
 * registration event (so a cauldron takes the bucket's purity and the tooltip shows it). The second half needs patch
 * {@code thirst_untagged_water}: the mod's furnace check throws on a container without a tag, and Skyroot water
 * buckets filled before this patch have none.
 *
 * @since 0.1.154
 */
public final class SkyrootBuckets {
    public static final String PATCH = "thirst_skyroot_bucket";
    private static final int NONE = Integer.MIN_VALUE;
    /** The purity of the source the bucket is about to scoop, on the thread that uses it. */
    private static final ThreadLocal<int[]> PENDING = ThreadLocal.withInitial(() -> new int[]{NONE});
    private static boolean registered;

    private SkyrootBuckets() {}

    static void init(IEventBus forge) {
        forge.addListener((ServerAboutToStartEvent e) -> register());
    }

    private static synchronized void register() {
        if (registered || !Patches.isOn(PATCH) || !Patches.isOn("thirst_untagged_water") || !Thirst.loaded()) return;
        Item bucket = ForgeRegistries.ITEMS.getValue(new ResourceLocation("aether", "skyroot_water_bucket"));
        if (bucket == null || bucket == Items.AIR) return;
        registered = Thirst.registerWaterContainer(bucket);
    }

    /** At the head of the bucket's use: the purity of the water source the player looks at, as vanilla's bucket aims. */
    public static void beforeUse(Level level, Player player) {
        int[] pending = PENDING.get();
        pending[0] = NONE;
        if (level == null || player == null || !Thirst.loaded()) return;
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getViewVector(1.0F).scale(player.getBlockReach()));
        BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.SOURCE_ONLY, player));
        if (hit.getType() != HitResult.Type.BLOCK) return;
        FluidState fluid = level.getFluidState(hit.getBlockPos());
        if (!fluid.is(FluidTags.WATER) || !fluid.isSource()) return;
        pending[0] = Thirst.waterPurityAt(level, hit.getBlockPos()).orElse(NONE);
    }

    /** Where the filled bucket is handed to the player: a water bucket gets the purity read before. */
    public static ItemStack stamp(ItemStack filled) {
        int[] pending = PENDING.get();
        int purity = pending[0];
        pending[0] = NONE;
        if (purity < WaterPurityRules.DIRTY || purity > WaterPurityRules.PURIFIED || filled == null || filled.isEmpty()) return filled;
        if (filled.getItem() instanceof BucketItem bucket && bucket.getFluid().isSame(Fluids.WATER)) filled.getOrCreateTag().putInt("Purity", purity);
        return filled;
    }
}
