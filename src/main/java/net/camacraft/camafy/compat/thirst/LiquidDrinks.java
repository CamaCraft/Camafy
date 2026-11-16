package net.camacraft.camafy.compat.thirst;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.data.PlayerSessions;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.network.NetworkEvent;

import javax.annotation.Nullable;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * Drinking a liquid straight from the world, the way Thirst Was Taken drinks water: crouch, have an
 * empty hand (both hands when Thirst Was Taken's own {@code DrinkBothHandNeeded} is on, its
 * default) and right-click the liquid. Works for every liquid a mod has registered a
 * {@link LiquidDrink} for; the mod decides what a mouthful does, Camafy does the rest: the client
 * half ({@code client.thirst.LiquidDrinkingClient}) finds the liquid under the crosshair and sends
 * it on the optional {@code camafy:thirst} channel, and the server checks it ({@link #drink}),
 * drinks, adds the thirst through {@link Thirst}, plays the sound and uses the block up when the
 * provider says so.
 *
 * <p>Water (anything tagged {@code #minecraft:water}) is left to Thirst Was Taken. Settings in
 * {@code camafy-common.toml} under {@code [thirst]}: on with Thirst Was Taken installed and its own
 * {@code canDrinkByHand} on ({@code handDrinkingFollowsThirst}, 0.1.42: the mod's one switch for
 * drinking from the world decides for every liquid, not only its water), off without the mod unless
 * {@code handDrinkingWithoutThirst}, and a cooldown between mouthfuls.
 *
 * @since 0.1.21
 */
public final class LiquidDrinks {
    /** Optional on both sides: clients and servers without Camafy's channel never send or expect it. */
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("thirst"), "1");

    private static final List<LiquidDrink> PROVIDERS = new CopyOnWriteArrayList<>();
    private static final PlayerSessions<long[]> LAST_SIP = PlayerSessions.create(id -> new long[]{Long.MIN_VALUE});

    private LiquidDrinks() {}

    /** Called once from Camafy's mod constructor. */
    public static void init() {
        NET.serverbound(DrinkMessage.class, DrinkMessage::encode, DrinkMessage::decode, DrinkMessage::handle);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, LiquidDrinks::onRightClickBlockServer);
    }

    /** Adds what drinking a mod's liquids does. Providers are asked in the order they were registered. */
    public static void register(LiquidDrink provider) {
        PROVIDERS.add(provider);
    }

    /**
     * Whether drinking liquids by hand is on: the setting, and Thirst Was Taken installed (with its own
     * {@code canDrinkByHand} on, unless {@code handDrinkingFollowsThirst} is off) or, without the mod,
     * {@code handDrinkingWithoutThirst}. Asked on both sides before a click is sent or served.
     */
    public static boolean enabled() {
        if (!CamafyConfig.handDrinking()) return false;
        if (Thirst.loaded()) return !CamafyConfig.handDrinkingFollowsThirst() || Thirst.canDrinkByHand();
        return CamafyConfig.handDrinkingWithoutThirst();
    }

    /** The provider for a fluid, or null when nobody's liquid it is, or it is water (Thirst Was Taken's own). */
    @Nullable
    public static LiquidDrink provider(Fluid fluid) {
        if (fluid == null || fluid == Fluids.EMPTY || fluid.defaultFluidState().is(FluidTags.WATER)) return null;
        for (LiquidDrink p : PROVIDERS) {
            if (p.handles(fluid)) return p;
        }
        return null;
    }

    /** Whether a fluid can be drunk by hand right now (both sides). */
    public static boolean drinkable(Fluid fluid) {
        return enabled() && provider(fluid) != null;
    }

    /** Ticks between two mouthfuls ({@code thirst.handDrinkingCooldownTicks}). */
    public static int cooldownTicks() {
        return CamafyConfig.handDrinkingCooldownTicks();
    }

    /**
     * The liquid block a player is looking at within reach, through anything see-through but in front
     * of any solid block, or null. (Vanilla's crosshair ignores liquids.)
     */
    @Nullable
    public static BlockPos lookedAtLiquid(Player player) {
        Level level = player.level();
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getViewVector(1.0F).scale(player.getBlockReach()));
        BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, player));
        if (hit.getType() != HitResult.Type.BLOCK) return null;
        BlockPos pos = hit.getBlockPos();
        return level.getFluidState(pos).isEmpty() ? null : pos;
    }

    /**
     * Drinks a mouthful of the liquid at {@code pos} (server). Checks the setting, the hand, reach,
     * the liquid, its provider and the cooldown. Returns whether the player drank.
     */
    public static boolean drink(ServerPlayer player, BlockPos pos) {
        if (!enabled() || !player.isAlive() || player.isSpectator() || !player.getMainHandItem().isEmpty()) return false;
        // 0.1.111: carrying a block or a mob with Carry On fills both arms, though the hand slots stay empty
        if (net.camacraft.camafy.compat.carryon.CarryOn.isCarrying(player)) return false;
        ServerLevel level = player.serverLevel();
        double reach = player.getBlockReach() + 1.5;
        if (player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) > reach * reach) return false;
        if (!level.isLoaded(pos) || !level.mayInteract(player, pos)) return false;
        FluidState state = level.getFluidState(pos);
        if (state.isEmpty()) return false;
        LiquidDrink provider = provider(state.getType());
        if (provider == null || !provider.canDrink(level, pos, state, player)) return false;

        long now = level.getGameTime();
        long[] last = LAST_SIP.get(player);
        if (last[0] != Long.MIN_VALUE && now >= last[0] && now - last[0] < cooldownTicks()) return false;
        // the place is the client's word (0.1.88): some of the liquid must be in the player's sight, or a client drank,
        // and with a liquid that is used up took the block away, through a wall
        if (!inSight(level, player, pos, state)) return false;
        last[0] = now;

        LiquidDrink.Mouthful mouthful = provider.drink(level, pos, state, player);
        if (mouthful == null) mouthful = LiquidDrink.Mouthful.NOTHING;
        Thirst.drink(player, mouthful.thirst(), mouthful.quenched());
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.GENERIC_DRINK, SoundSource.PLAYERS, 0.5F,
                level.random.nextFloat() * 0.1F + 0.9F);
        level.gameEvent(player, GameEvent.DRINK, player.position());
        // taking the block away is a change to the world no block event announces: a match or a zone may forbid it here
        if (mouthful.usesUp() && net.camacraft.camafy.minigame.MatchPolicies.mayAlter(level, pos, player)) useUp(level, pos);
        return true;
    }

    /**
     * Whether any of the liquid at {@code pos} can be seen from the player's eyes: its surface at nine points, its
     * middle, and the point of it nearest the eyes (a pool sunk into the ground shows only the far side of its surface
     * from a few blocks back; a fall of liquid at head height only its side). A point is seen when the ray to it ends
     * in that block or in liquid before it (the same pool), not in a block that stands in the way.
     */
    private static boolean inSight(ServerLevel level, ServerPlayer player, BlockPos pos, FluidState state) {
        Vec3 eye = player.getEyePosition();
        double x = pos.getX(), y = pos.getY(), z = pos.getZ();
        double top = y + Math.max(0.05, Math.min(1.0, state.getHeight(level, pos)) - 0.01);
        if (sees(level, player, eye, Vec3.atCenterOf(pos), pos)) return true;
        Vec3 near = new Vec3(Math.max(x + 0.01, Math.min(x + 0.99, eye.x)), Math.max(y + 0.01, Math.min(top, eye.y)),
                Math.max(z + 0.01, Math.min(z + 0.99, eye.z)));
        if (sees(level, player, eye, near, pos)) return true;
        for (double dx = 0.1; dx < 1.0; dx += 0.4) {
            for (double dz = 0.1; dz < 1.0; dz += 0.4) {
                if (sees(level, player, eye, new Vec3(x + dx, top, z + dz), pos)) return true;
            }
        }
        return false;
    }

    private static boolean sees(ServerLevel level, ServerPlayer player, Vec3 eye, Vec3 point, BlockPos pos) {
        BlockHitResult hit = level.clip(new ClipContext(eye, point, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, player));
        if (hit.getType() != HitResult.Type.BLOCK) return true;
        BlockPos met = hit.getBlockPos();
        return met.equals(pos) || !level.getFluidState(met).isEmpty();
    }

    /** Takes the liquid out of the block: a liquid block becomes air, a waterlogged block gives its liquid up. */
    private static void useUp(ServerLevel level, BlockPos pos) {
        BlockState block = level.getBlockState(pos);
        if (block.getBlock() instanceof LiquidBlock) {
            level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 11);
        } else if (block.getBlock() instanceof BucketPickup pickup) {
            pickup.pickupBlock(level, pos, block);
        }
    }

    /**
     * The click that drinks is aimed through the liquid at whatever is behind it, and the client
     * sends that use to the server as usual: the server must not also open the door or flip the lever
     * behind a pool the player is drinking from.
     */
    private static void onRightClickBlockServer(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().isClientSide() || event.getHand() != InteractionHand.MAIN_HAND) return;
        Player player = event.getEntity();
        if (!player.isCrouching() || !player.getMainHandItem().isEmpty() || !enabled()) return;
        if (net.camacraft.camafy.compat.carryon.CarryOn.isCarrying(player)) return;
        BlockPos liquid = lookedAtLiquid(player);
        if (liquid == null || liquid.equals(event.getPos()) || !drinkable(player.level().getFluidState(liquid).getType())) return;
        Vec3 eye = player.getEyePosition();
        if (eye.distanceToSqr(Vec3.atCenterOf(liquid)) >= eye.distanceToSqr(event.getHitVec().getLocation())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    /** The client asks to drink the liquid at a block. */
    public record DrinkMessage(BlockPos pos) {
        static void encode(DrinkMessage msg, FriendlyByteBuf buf) {
            buf.writeBlockPos(msg.pos);
        }

        static DrinkMessage decode(FriendlyByteBuf buf) {
            return new DrinkMessage(buf.readBlockPos());
        }

        static void handle(DrinkMessage msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleServer(ctx, player -> drink(player, msg.pos));
        }
    }
}
