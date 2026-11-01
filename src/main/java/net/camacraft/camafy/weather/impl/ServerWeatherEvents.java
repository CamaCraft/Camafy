package net.camacraft.camafy.weather.impl;

import net.camacraft.camafy.weather.Weathers;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerWakeUpEvent;
import net.minecraftforge.event.entity.player.SleepingTimeCheckEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;

/** The server side of local weather, wired to Forge's events. */
public final class ServerWeatherEvents {
    private ServerWeatherEvents() {}

    public static void register(IEventBus forgeBus) {
        forgeBus.addListener(ServerWeatherEvents::onLevelLoad);
        forgeBus.addListener(ServerWeatherEvents::onLevelUnload);
        forgeBus.addListener(ServerWeatherEvents::onLevelTick);
        forgeBus.addListener(ServerWeatherEvents::onWakeUp);
        forgeBus.addListener(EventPriority.LOW, ServerWeatherEvents::onSleepCheck);
        forgeBus.addListener((PlayerEvent.PlayerLoggedInEvent e) -> reset(e.getEntity()));
        forgeBus.addListener((PlayerEvent.PlayerRespawnEvent e) -> reset(e.getEntity()));
        forgeBus.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> reset(e.getEntity()));
        forgeBus.addListener((RegisterCommandsEvent e) -> WeatherCommands.register(e.getDispatcher()));
    }

    private static void onLevelLoad(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level) LevelWeather.of(level);
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) LevelWeather.detach(level);
    }

    private static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (!(event.level instanceof ServerLevel level)) return;
        if (event.phase == TickEvent.Phase.START) {
            // Vanilla's own weather cycle, sleeping and login packets run with no context: the background.
            WeatherHooks.slot(level).clearContext();
        } else {
            WeatherHooks.slot(level).clearContext();
            if (net.camacraft.camafy.tick.TickRates.of(level).runsNormally()) LevelWeather.of(level).tick(); // frozen (/tick): the weather stands still
        }
    }

    /**
     * {@code ServerLevel.wakeUpAllPlayers} (everyone slept through the night) wakes each sleeper with
     * {@code stopSleepInBed(false, false)}; nothing else on the server does.
     */
    private static void onWakeUp(PlayerWakeUpEvent event) {
        if (event.wakeImmediately() || event.updateLevel()) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        BlockPos pos = player.getSleepingPos().orElse(player.blockPosition());
        LevelWeather.of(player.serverLevel()).noteSleeper(pos);
    }

    /**
     * Vanilla lets players sleep when {@code !level.isDay()}, which a global thunderstorm makes true
     * everywhere. With local weather the bed's own weather decides: the same sum vanilla does, with
     * the rain and thunder at the bed. Only where a cell covers the bed; elsewhere vanilla decides.
     */
    private static void onSleepCheck(SleepingTimeCheckEvent event) {
        if (event.getResult() != Event.Result.DEFAULT) return;
        Player player = event.getEntity();
        if (!(player.level() instanceof ServerLevel level)) return;
        WeatherSource src = WeatherHooks.source(level);
        if (src == null || src.isEmpty()) return;
        BlockPos pos = event.getSleepingLocation().orElse(player.blockPosition());
        double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
        if (!WeatherMath.covered(src.candidates(x, z), x, y, z)) return;
        event.setResult(isDayAt(level, pos) ? Event.Result.DENY : Event.Result.ALLOW);
    }

    /** Vanilla's {@code Level.isDay()} ({@code updateSkyBrightness}'s sum), with the weather at {@code pos}. */
    public static boolean isDayAt(ServerLevel level, BlockPos pos) {
        if (level.dimensionType().hasFixedTime()) return false;
        return Weathers.withContext(level, pos, () -> {
            double rain = 1.0 - level.getRainLevel(1.0F) * 5.0F / 16.0;
            double thunder = 1.0 - level.getThunderLevel(1.0F) * 5.0F / 16.0;
            double time = 0.5 + 2.0 * Mth.clamp(Mth.cos(level.getTimeOfDay(1.0F) * ((float) Math.PI * 2F)), -0.25, 0.25);
            return (int) ((1.0 - time * rain * thunder) * 11.0) < 4;
        });
    }

    private static void reset(Player player) {
        if (player instanceof ServerPlayer sp) WeatherSync.requestReset(sp);
    }
}
