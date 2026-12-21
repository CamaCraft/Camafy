package net.camacraft.camafy.compat.thirst.impl;

import dev.ghen.thirst.foundation.common.capability.IThirst;
import dev.ghen.thirst.foundation.common.capability.ModCapabilities;
import dev.ghen.thirst.foundation.config.ClientConfig;
import dev.ghen.thirst.foundation.config.CommonConfig;
import net.minecraft.world.entity.player.Player;

/**
 * Thirst Was Taken's side of {@link ThirstBridge}: its player capability
 * ({@code ModCapabilities.PLAYER_THIRST}, an {@code IThirst}) and two of its config values. The
 * only class in Camafy that names the mod's classes (the build checks it); loaded through
 * {@code SoftDep} only when the mod is installed. Compiled against the 1.20.1-1.4.0 jar.
 */
public final class ThirstImpl implements ThirstBridge {
    public ThirstImpl() {
        // touch the capability now, so a mod build without it fails here and SoftDep falls back
        if (ModCapabilities.PLAYER_THIRST == null) throw new IllegalStateException("no PLAYER_THIRST capability");
    }

    @Override
    public void drink(Player player, int thirst, int quenched) {
        player.getCapability(ModCapabilities.PLAYER_THIRST).ifPresent(cap -> cap.drink(player, thirst, quenched));
    }

    @Override
    public int[] values(Player player) {
        IThirst cap = player.getCapability(ModCapabilities.PLAYER_THIRST).resolve().orElse(null);
        return cap == null ? null : new int[]{cap.getThirst(), cap.getQuenched()};
    }

    @Override
    public void set(Player player, int thirst, int quenched) {
        player.getCapability(ModCapabilities.PLAYER_THIRST).ifPresent(cap -> {
            cap.setThirst(thirst);
            cap.setQuenched(quenched);
            cap.updateThirstData(player);
        });
    }

    @Override
    public boolean running(Player player) {
        IThirst cap = player.getCapability(ModCapabilities.PLAYER_THIRST).resolve().orElse(null);
        return cap == null || cap.getShouldTickThirst();
    }

    @Override
    public void setRunning(Player player, boolean running) {
        player.getCapability(ModCapabilities.PLAYER_THIRST).ifPresent(cap -> {
            cap.setShouldTickThirst(running);
            cap.updateThirstData(player);
        });
    }

    @Override
    public boolean bothHandsNeeded() {
        try {
            return ClientConfig.DRINK_BOTH_HAND_NEEDED.get();
        } catch (IllegalStateException | NullPointerException e) {
            return true; // its default, before (or without) its client config
        }
    }

    @Override
    public boolean waterByHand() {
        try {
            return CommonConfig.CAN_DRINK_BY_HAND.get();
        } catch (IllegalStateException | NullPointerException e) {
            return false;
        }
    }

    @Override
    public int blockPurity(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos) {
        return dev.ghen.thirst.content.purity.WaterPurity.getBlockPurity(level, pos);
    }

    @Override
    public boolean waterContainer(net.minecraft.world.item.ItemStack stack) {
        return dev.ghen.thirst.content.purity.WaterPurity.isWaterFilledContainer(stack);
    }

    @Override
    public void registerWaterContainer(net.minecraft.world.item.Item item) {
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                (dev.ghen.thirst.foundation.common.event.RegisterThirstValueEvent e) -> e.addContainer(item));
    }

    @Override
    public int runningWaterBonus() {
        try {
            return CommonConfig.RUNNING_WATER_PURIFICATION_AMOUNT.get().intValue();
        } catch (IllegalStateException | NullPointerException e) {
            return 1; // its default, before its config is loaded
        }
    }
}
