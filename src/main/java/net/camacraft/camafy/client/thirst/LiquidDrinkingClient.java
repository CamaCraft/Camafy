package net.camacraft.camafy.client.thirst;

import net.camacraft.camafy.compat.thirst.LiquidDrinks;
import net.camacraft.camafy.compat.thirst.Thirst;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.material.FluidState;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * The client half of {@link LiquidDrinks}: crouching with an empty hand (both, when Thirst Was
 * Taken's {@code DrinkBothHandNeeded} is on) and right-clicking a drinkable liquid, over a block or
 * over air, sends the liquid's block to the server. Listens to the same two events Thirst Was
 * Taken's own water drinking does; a click that drinks doesn't also use the block behind the liquid.
 *
 * @since 0.1.21
 */
public final class LiquidDrinkingClient {
    /** When the last mouthful was asked for (client game time), or never. */
    private static long lastSent = Long.MIN_VALUE;

    private LiquidDrinkingClient() {}

    public static void bootstrap(IEventBus forgeBus) {
        forgeBus.addListener(LiquidDrinkingClient::onRightClickBlock);
        forgeBus.addListener(LiquidDrinkingClient::onRightClickEmpty);
    }

    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().isClientSide() || event.getHand() != InteractionHand.MAIN_HAND) return;
        if (tryDrink(event.getEntity())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
        }
    }

    private static void onRightClickEmpty(PlayerInteractEvent.RightClickEmpty event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        tryDrink(event.getEntity());
    }

    private static boolean tryDrink(Player player) {
        if (player != Minecraft.getInstance().player || !LiquidDrinks.enabled()) return false;
        if (!player.isCrouching() || player.isSpectator() || !player.getMainHandItem().isEmpty()) return false;
        if (Thirst.bothHandsNeeded() && !player.getOffhandItem().isEmpty()) return false;
        // 0.1.111: carrying something with Carry On fills both arms
        if (net.camacraft.camafy.compat.carryon.CarryOn.isCarrying(player)) return false;
        long now = player.level().getGameTime();
        // a fresh world's clock may be behind the last one's: only a sip in the recent past waits
        if (lastSent != Long.MIN_VALUE && now >= lastSent && now - lastSent < LiquidDrinks.cooldownTicks()) return false;
        BlockPos pos = LiquidDrinks.lookedAtLiquid(player);
        if (pos == null) return false;
        FluidState state = player.level().getFluidState(pos);
        if (!LiquidDrinks.drinkable(state.getType())) return false;
        lastSent = now;
        LiquidDrinks.NET.toServer(new LiquidDrinks.DrinkMessage(pos));
        player.swing(InteractionHand.MAIN_HAND);
        return true;
    }
}
