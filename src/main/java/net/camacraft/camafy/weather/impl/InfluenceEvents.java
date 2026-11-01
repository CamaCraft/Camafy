package net.camacraft.camafy.weather.impl;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.IEventBus;

/** The server side of atmospheric influences ({@link LevelInfluences}), wired to Forge's events. */
public final class InfluenceEvents {
    private InfluenceEvents() {}

    public static void register(IEventBus forgeBus) {
        forgeBus.addListener(InfluenceEvents::onLevelTick);
        forgeBus.addListener((PlayerEvent.PlayerLoggedInEvent e) -> arrival(e.getEntity()));
        forgeBus.addListener((PlayerEvent.PlayerRespawnEvent e) -> arrival(e.getEntity()));
        forgeBus.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> arrival(e.getEntity()));
        forgeBus.addListener((LevelEvent.Unload e) -> {
            if (e.getLevel().isClientSide()) ClientInfluences.clear();
        });
    }

    private static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        if (!net.camacraft.camafy.tick.TickRates.of(level).runsNormally()) return; // frozen (/tick)
        LevelInfluences.of(level).tick(level);
    }

    private static void arrival(Player player) {
        if (player instanceof ServerPlayer sp && sp.level() instanceof ServerLevel level) LevelInfluences.of(level).noteArrival(sp);
    }
}
