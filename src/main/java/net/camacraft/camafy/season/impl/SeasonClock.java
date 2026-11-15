package net.camacraft.camafy.season.impl;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.command.CamafyCommands;
import net.camacraft.camafy.compat.sereneseasons.SereneSeasons;
import net.camacraft.camafy.data.SavedDataUtil;
import net.camacraft.camafy.season.Season;
import net.camacraft.camafy.season.SeasonConfig;
import net.camacraft.camafy.season.SeasonState;
import net.camacraft.camafy.season.Seasons;
import net.camacraft.camafy.tick.TickRates;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.Arrays;
import java.util.Locale;

/**
 * The server half of {@link Seasons}: each world's offset into its year (saved data {@code camafy_seasons}), Serene
 * Seasons driven from it, clients told ({@link SeasonNet}), and {@code /seasons}.
 *
 * @since 0.1.59
 */
public final class SeasonClock {
    private static final String DATA = "camafy_seasons";
    private static final int SYNC_INTERVAL = 20;

    private SeasonClock() {
    }

    public static void init(IEventBus forge) {
        SeasonNet.init();
        forge.addListener(SeasonClock::onLevelTick);
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> sendTo(e.getEntity()));
        forge.addListener((PlayerEvent.PlayerRespawnEvent e) -> sendTo(e.getEntity()));
        forge.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> sendTo(e.getEntity()));
        forge.addListener((RegisterCommandsEvent e) -> register(e.getDispatcher()));
        CamafyCommands.add("seasons", "the season: query, set <sub_season> (with Serene Seasons, /season too)");
    }

    /** The world's offset into its year, and what was last written to Serene Seasons and told to clients. */
    static final class Data extends SavedData {
        long offset;
        boolean started;
        // transient: what this session last wrote to Serene Seasons, last sent its clients, and last told Camafy's clients
        int lastSereneTicks = -1;
        int lastSereneSent = Integer.MIN_VALUE;
        long lastSyncedPosition = Long.MIN_VALUE;
        boolean lastSyncedAdvancing;

        static Data load(CompoundTag tag) {
            Data d = new Data();
            d.offset = tag.getLong("Offset");
            d.started = tag.getBoolean("Started");
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putLong("Offset", offset);
            tag.putBoolean("Started", started);
            return tag;
        }
    }

    private static Data data(ServerLevel level) {
        return SavedDataUtil.get(level, DATA, Data::load, Data::new);
    }

    /** The world's running day time: never wrapped (Genesis wraps only {@code Level.getDayTime}). */
    static long running(ServerLevel level) {
        return level.getLevelData().getDayTime();
    }

    /** A year in day-time ticks: Serene Seasons' cycle where it runs, else {@code seasons.yearDays}. */
    static long yearTicks(ServerLevel level) {
        if (SereneSeasons.available() && SereneSeasons.whitelisted(level)) {
            int cycle = SereneSeasons.cycleDuration();
            if (cycle > 0) return cycle;
        }
        return SeasonConfig.yearDays() * 24000L;
    }

    /** Where the world is in its year now (call only where {@link Seasons#runsIn} holds). */
    public static SeasonState state(ServerLevel level) {
        Data d = data(level);
        long year = yearTicks(level);
        if (!d.started) start(level, d, year);
        return new SeasonState(year, Math.floorMod(running(level) + d.offset, year));
    }

    /**
     * The first time a world has seasons: where Serene Seasons already is (a world that ran it before keeps its
     * season), else the first day of early spring, starting today (so sub-seasons turn at the clock's midnight).
     */
    private static void start(ServerLevel level, Data d, long year) {
        long run = running(level);
        int serene = SereneSeasons.available() && SereneSeasons.whitelisted(level) ? SereneSeasons.cycleTicks(level) : -1;
        d.offset = serene >= 0 ? serene - Math.floorMod(run, year) : -(run - Math.floorMod(run, 24000L));
        d.started = true;
        d.setDirty();
    }

    /** Whether the world's day time moves (and with it the season). */
    static boolean advancing(ServerLevel level) {
        return level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT) && !TickRates.of(level).isFrozen();
    }

    private static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level) || !Seasons.runsIn(level)) return;
        Data d = data(level);
        long year = yearTicks(level);
        if (!d.started) start(level, d, year);
        long position = Math.floorMod(running(level) + d.offset, year);
        // the server's own tick count: game time stands still under /tick freeze, so a sync timed by it never came (0.1.62)
        boolean announce = level.getServer().getTickCount() % SYNC_INTERVAL == 0;
        if (drivesSereneSeasons(level) && year <= Integer.MAX_VALUE) {
            int current = SereneSeasons.cycleTicks(level);
            if (d.lastSereneTicks >= 0 && current >= 0 && current != d.lastSereneTicks) {
                // someone else set Serene Seasons' counter (its /season set): keep it, as an offset
                d.offset += current - position;
                d.setDirty();
                position = current;
                announce = true;
                d.lastSyncedPosition = Long.MIN_VALUE;
            }
            // sent at a sync tick whenever it differs from what its clients were last sent (until 0.1.62 only when it changed
            // on that very tick: a /time jump between two sync ticks never reached them while the clock stood or crept)
            boolean send = announce && (int) position != d.lastSereneSent;
            SereneSeasons.setCycleTicks(level, (int) position, send);
            if (send) d.lastSereneSent = (int) position;
            d.lastSereneTicks = (int) position;
        }
        if (announce) {
            boolean advancing = advancing(level);
            if (position != d.lastSyncedPosition || advancing != d.lastSyncedAdvancing) {
                d.lastSyncedPosition = position;
                d.lastSyncedAdvancing = advancing;
                SeasonNet.broadcast(level, year, position, advancing);
            }
        }
    }

    /** Whether Serene Seasons' counter in this world follows Camafy's clock (its own advance is then stood down). */
    public static boolean drivesSereneSeasons(ServerLevel level) {
        return SeasonConfig.driveSereneSeasons() && Seasons.enabled() && SereneSeasons.available() && SereneSeasons.whitelisted(level);
    }

    /** For Serene Seasons' tick mixin, which can't see the level: whether Camafy drives it at all. */
    public static boolean drivesSereneSeasons() {
        return SeasonConfig.driveSereneSeasons() && Seasons.enabled() && SereneSeasons.available();
    }

    private static void sendTo(net.minecraft.world.entity.player.Player player) {
        if (!(player instanceof ServerPlayer sp) || !(sp.level() instanceof ServerLevel level)) return;
        if (!Seasons.runsIn(level)) {
            SeasonNet.sendNone(sp, level);
            return;
        }
        SeasonState s = state(level);
        SeasonNet.send(sp, level, s.yearTicks(), s.position(), advancing(level));
    }

    /** Moves the world to the start of a sub-season at the same time of day; the clock itself is untouched. */
    public static void setSubSeason(ServerLevel level, Season.SubSeason sub) {
        Data d = data(level);
        long year = yearTicks(level);
        if (!d.started) start(level, d, year);
        long run = running(level);
        long target = sub.ordinal() * year / 12L + Math.floorMod(run, 24000L);
        d.offset = target - Math.floorMod(run, year);
        d.setDirty();
        d.lastSyncedPosition = Long.MIN_VALUE;
        if (drivesSereneSeasons(level)) {
            SereneSeasons.setCycleTicks(level, (int) Math.floorMod(target, year), true);
            d.lastSereneTicks = (int) Math.floorMod(target, year);
            d.lastSereneSent = d.lastSereneTicks;
        }
        for (ServerPlayer p : level.players()) sendTo(p);
    }

    // ---- /seasons ------------------------------------------------------------------------------------------------

    private static final SimpleCommandExceptionType NO_SEASONS = new SimpleCommandExceptionType(
            Component.literal("This world has no seasons (Camafy's [seasons] in camafy-common.toml, or Serene Seasons' whitelisted_dimensions)"));
    private static final SimpleCommandExceptionType BAD_SEASON = new SimpleCommandExceptionType(
            Component.literal("Unknown sub-season: early_spring, mid_spring, late_spring, early_summer ... late_winter"));

    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("seasons")
                .executes(SeasonClock::query)
                .then(Commands.literal("set").requires(net.camacraft.camafy.permission.Permissions.require("camafy", "command.seasons.set", 2))
                        .then(Commands.argument("sub_season", StringArgumentType.word())
                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(
                                        Arrays.stream(Season.SubSeason.values()).map(Season.SubSeason::id), b))
                                .executes(SeasonClock::set))));
    }

    private static int query(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerLevel level = ctx.getSource().getLevel();
        if (!Seasons.runsIn(level)) throw NO_SEASONS.create();
        SeasonState s = state(level);
        int perSeason = (int) Math.max(1L, s.yearTicks() / 4L / 24000L);
        String text = String.format(Locale.ROOT, "%s (%s): day %d of %d, %d days a season%s%s",
                s.subSeason().id(), s.season().name().toLowerCase(Locale.ROOT), s.dayOfYear() + 1, (int) (s.yearTicks() / 24000L),
                perSeason, advancing(level) ? "" : " (the day isn't moving)",
                drivesSereneSeasons(level) ? "; Serene Seasons follows" : "");
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return s.subSeason().ordinal() + 1;
    }

    private static int set(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerLevel level = ctx.getSource().getLevel();
        if (!Seasons.runsIn(level)) throw NO_SEASONS.create();
        String name = StringArgumentType.getString(ctx, "sub_season").toUpperCase(Locale.ROOT);
        Season.SubSeason sub;
        try {
            sub = Season.SubSeason.valueOf(name);
        } catch (IllegalArgumentException e) {
            throw BAD_SEASON.create();
        }
        setSubSeason(level, sub);
        ctx.getSource().sendSuccess(() -> Component.literal("The season is now " + sub.id()), true);
        Camafy.LOGGER.info("[Camafy] {} set the season of {} to {}", ctx.getSource().getTextName(), level.dimension().location(), sub.id());
        return sub.ordinal() + 1;
    }
}
