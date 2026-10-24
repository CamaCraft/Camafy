package net.camacraft.camafy.weather.impl;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.data.SavedDataUtil;
import net.camacraft.camafy.util.log.LogOnce;
import net.camacraft.camafy.weather.BackgroundMode;
import net.camacraft.camafy.weather.CellSpec;
import net.camacraft.camafy.weather.CellTicker;
import net.camacraft.camafy.weather.SpawnRules;
import net.camacraft.camafy.weather.VanillaWeather;
import net.camacraft.camafy.weather.WeatherCell;
import net.camacraft.camafy.weather.WeatherEvent;
import net.camacraft.camafy.weather.WeatherType;
import net.camacraft.camafy.weather.Weathers;
import net.camacraft.camafy.weather.Wind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One dimension's weather cells on the server: saved with the level ({@code data/camafy_weather.dat}),
 * advanced at the end of each level tick, spawned, synced. Server thread only (except
 * {@link #candidates}, which any thread may call).
 */
public final class LevelWeather extends SavedData implements WeatherSource {
    public static final String DATA_NAME = "camafy_weather";
    private static final int REFRESH_INTERVAL = 100;

    final ServerLevel level;
    final List<CellImpl> cells = new ArrayList<>();
    private final List<CellImpl> cellsView = Collections.unmodifiableList(cells);
    final Long2ObjectOpenHashMap<CellImpl> byId = new Long2ObjectOpenHashMap<>();
    private final CellIndex index = new CellIndex();
    private volatile int count;
    private long nextId = 1;
    final RandomSource random = RandomSource.create();
    private int spawnClock;
    boolean reindex;
    /** Something clients can't predict changed this tick (a cell started, ended, or was changed). */
    boolean changed;
    boolean frozen;
    private boolean ticking;
    private @Nullable VanillaWeather lastBackground;
    private final List<BlockPos> sleepers = new ArrayList<>();
    private boolean offChecked;
    /** No cell starts on its own before this game time (a {@code /weather clear <duration>}); saved with the level. */
    private long calmUntil = Long.MIN_VALUE;

    private LevelWeather(ServerLevel level) {
        this.level = level;
    }

    /** The level's weather state, created (or loaded) on first use. */
    public static LevelWeather of(ServerLevel level) {
        WeatherSource attached = WeatherHooks.source(level);
        if (attached instanceof LevelWeather lw) return lw;
        LevelWeather lw = SavedDataUtil.get(level, DATA_NAME, tag -> load(level, tag), () -> new LevelWeather(level));
        WeatherHooks.slot(level).source = lw;
        return lw;
    }

    // ---- WeatherSource ------------------------------------------------------------------------

    @Override public boolean isEmpty() { return count == 0; }
    @Override public WeatherCell[] candidates(double x, double z) { return index.candidates(x, z); }
    @Override public List<CellImpl> cells() { return cellsView; }
    @Override public boolean frozen() { return frozen; }

    public @Nullable CellImpl byId(long id) {
        return byId.get(id);
    }

    /** Makes the spawner and sampling repeatable (tests). */
    public void reseed(long seed) {
        random.setSeed(seed);
    }

    // ---- starting and ending ------------------------------------------------------------------

    /** Starts a cell (firing {@link WeatherEvent.CellStart}); null if a listener cancelled it. */
    public @Nullable CellImpl spawn(CellSpec spec, WeatherEvent.Cause cause) {
        if (!spec.hasPosition()) throw new IllegalArgumentException("CellSpec needs a position: call at(x, z)");
        WeatherType type = spec.type();
        CellImpl c = new CellImpl(this, nextId, type);
        c.x = c.prevX = spec.x();
        c.z = c.prevZ = spec.z();
        c.radius = spec.requestedRadius() != null ? spec.requestedRadius() : type.sampleRadius(random);
        c.prevRadius = c.radius;
        c.driftLocked = spec.locksDrift();
        c.falloff = type.falloff();
        c.strength = spec.requestedStrength() != null ? Mth.clamp(spec.requestedStrength(), 0, 1) : type.sampleStrength(random);
        c.remaining = spec.requestedDuration() != null ? spec.requestedDuration() : type.sampleDuration(random);
        c.seed = random.nextLong();
        if (spec.requestedData() != null) c.data = spec.requestedData().copy();
        if (spec.startsAtFullIntensity()) c.fade = c.prevFade = 1.0F;
        if (spec.requestedVelocityX() != null && spec.requestedVelocityZ() != null) {
            c.vx = spec.requestedVelocityX();
            c.vz = spec.requestedVelocityZ();
        } else {
            aimDrift(c, true);
        }
        if (MinecraftForge.EVENT_BUS.post(new WeatherEvent.CellStart(level, c, cause))) return null;
        nextId++;
        cells.add(c);
        byId.put(c.id, c);
        count = cells.size();
        reindex = true;
        c.markChanged();
        rebuildIndexIfNeeded();
        setDirty();
        return c;
    }

    /** Ends a cell: it fades out, then is removed. */
    public void end(CellImpl c, WeatherEvent.Cause cause) {
        if (c.ending || c.removed) return;
        c.ending = true;
        c.markChanged();
        setDirty();
        MinecraftForge.EVENT_BUS.post(new WeatherEvent.CellEnd(level, c, cause));
    }

    /** Removes a cell at once. */
    public void remove(CellImpl c, WeatherEvent.Cause cause) {
        if (c.removed) return;
        boolean wasEnding = c.ending;
        c.ending = true;
        c.removed = true;
        if (ticking) {
            // Mid-tick (a cell ticker): the tick's removal pass takes it out.
            c.fade = 0.0F;
            if (!wasEnding) MinecraftForge.EVENT_BUS.post(new WeatherEvent.CellEnd(level, c, cause));
            return;
        }
        cells.remove(c);
        byId.remove(c.id);
        count = cells.size();
        reindex = true;
        changed = true;
        rebuildIndexIfNeeded();
        setDirty();
        if (!wasEnding) MinecraftForge.EVENT_BUS.post(new WeatherEvent.CellEnd(level, c, cause));
    }

    /**
     * Keeps natural weather from starting in this level for {@code ticks} (the spawner skips its checks;
     * cells started by command or API still start). 0 or less ends a calm early.
     */
    public void calm(int ticks) {
        calmUntil = ticks <= 0 ? Long.MIN_VALUE : level.getGameTime() + ticks;
        setDirty();
    }

    /** Whether a calm (see {@link #calm}) is running. */
    public boolean isCalm() {
        return level.getGameTime() < calmUntil;
    }

    /** Ticks of calm left, 0 when none. */
    public int calmRemaining() {
        long left = calmUntil - level.getGameTime();
        return left > 0 ? (int) Math.min(Integer.MAX_VALUE, left) : 0;
    }

    /** Ends every cell (of one type, if given). Returns how many ended. */
    public int endAll(@Nullable ResourceLocation type, WeatherEvent.Cause cause) {
        int n = 0;
        for (CellImpl c : new ArrayList<>(cells)) {
            if (c.ending || (type != null && !type.equals(c.typeId))) continue;
            end(c, cause);
            n++;
        }
        return n;
    }

    /** Removes every cell at once, without events (tests, world resets). */
    public void clearNow() {
        for (CellImpl c : cells) c.removed = true;
        cells.clear();
        byId.clear();
        count = 0;
        index.clear();
        changed = true;
        setDirty();
    }

    private void rebuildIndexIfNeeded() {
        if (!reindex) return;
        reindex = false;
        index.rebuild(cells);
    }

    // ---- ticking ------------------------------------------------------------------------------

    /** End of the level's tick. */
    public void tick() {
        boolean cycle = level.getGameRules().getBoolean(GameRules.RULE_WEATHER_CYCLE);
        if (frozen == cycle) {
            frozen = !cycle;
            for (CellImpl c : cells) c.markChanged();
        }

        if (!sleepers.isEmpty()) {
            if (cycle) endSleptCells();
            sleepers.clear();
        }
        // Every world with weather of its own: the overworld, and worlds made at runtime (Multiworld) that rain by themselves.
        if (net.camacraft.camafy.world.Dimensions.hasOwnWeather(level)) holdBackground(cycle);

        if (!cells.isEmpty()) {
            ticking = true;
            for (int i = 0; i < cells.size(); i++) {
                CellImpl c = cells.get(i);
                c.step(frozen);
                if (cycle && c.remaining > 0 && --c.remaining == 0) end(c, WeatherEvent.Cause.EXPIRED);
                if (!frozen && (c.age + (int) c.id) % REFRESH_INTERVAL == 0) {
                    // Re-aim wind-driven drift, and resend moving cells now and then so clients
                    // never drift apart from the server.
                    if (c.type.drift() == WeatherType.Drift.WITH_WIND && !c.ending && !c.driftLocked) aimDrift(c, false);
                    if (c.vx != 0 || c.vz != 0) c.markChanged();
                }
                for (CellTicker ticker : c.type.tickers()) {
                    try {
                        ticker.tick(level, c);
                    } catch (RuntimeException e) {
                        LogOnce.error(Camafy.LOGGER, "weather-ticker:" + c.typeId, "Weather type {}'s cell ticker failed; it keeps running, only this is logged once", c.typeId, e);
                    }
                }
                if (c.spanChanged()) reindex = true;
            }
            ticking = false;
            for (int i = cells.size() - 1; i >= 0; i--) {
                CellImpl c = cells.get(i);
                if (c.removed || (c.ending && c.fade <= 0.0F)) {
                    c.removed = true;
                    cells.remove(i);
                    byId.remove(c.id);
                    reindex = true;
                    changed = true;
                }
            }
            count = cells.size();
            rebuildIndexIfNeeded();
        }

        if (cycle && ++spawnClock >= SpawnRules.CHECK_INTERVAL) {
            spawnClock = 0;
            spawnCheck(activeAnchors());
        }

        WeatherEffects.tickServer(level, this);
        WeatherSync.tick(level, this, changed);

        VanillaWeather background = VanillaWeather.of(level);
        if (lastBackground != null && background != lastBackground) {
            MinecraftForge.EVENT_BUS.post(new WeatherEvent.BackgroundChange(level, lastBackground, background));
        }
        lastBackground = background;

        if (changed || !cells.isEmpty()) setDirty();
        changed = false;
    }

    private void aimDrift(CellImpl c, boolean first) {
        WeatherType type = c.type;
        if (type.maxDrift() <= 0) return;
        double speed = first ? type.sampleDrift(random) : Math.sqrt(c.vx * c.vx + c.vz * c.vz) * 20.0;
        double angle = random.nextDouble() * Math.PI * 2;
        if (type.drift() == WeatherType.Drift.WITH_WIND) {
            Vec3 w = Wind.base(level, c.x, level.getSeaLevel() + 32, c.z);
            if (w.horizontalDistanceSqr() > 1.0E-6) angle = Math.atan2(w.z, w.x);
            else if (!first) return;
        }
        double bpt = speed / 20.0;
        c.vx = Math.cos(angle) * bpt;
        c.vz = Math.sin(angle) * bpt;
    }

    // ---- sleeping -----------------------------------------------------------------------------

    /** A player slept through the night (vanilla woke everyone at dawn) at {@code pos}. */
    public void noteSleeper(BlockPos pos) {
        sleepers.add(pos);
    }

    /** Ends the cells that cover a sleeper and are cleared by sleep. */
    int endSleptCells() {
        int n = 0;
        for (CellImpl c : new ArrayList<>(cells)) {
            if (c.ending || !c.type.clearedBySleep()) continue;
            for (BlockPos p : sleepers) {
                if (c.covers(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5)) {
                    end(c, WeatherEvent.Cause.SLEEP);
                    n++;
                    break;
                }
            }
        }
        return n;
    }

    /** For tests: runs the sleep rule for sleepers at these positions now. */
    public int sleptThrough(List<BlockPos> positions) {
        sleepers.addAll(positions);
        int n = endSleptCells();
        sleepers.clear();
        return n;
    }

    // ---- the background (vanilla's global weather) ----------------------------------------------

    private void holdBackground(boolean cycle) {
        if (Weathers.backgroundMode() != BackgroundMode.OFF) {
            offChecked = false;
            return;
        }
        if (!(level.getLevelData() instanceof ServerLevelData data)) return;
        if (!offChecked) {
            // Rain already falling when the server started in OFF mode is cleared once.
            offChecked = true;
            if (data.isRaining() || data.isThundering()) {
                level.setWeatherParameters(0, ServerLevel.RAIN_DELAY.sample(random), false, false);
                Camafy.LOGGER.info("Weather: background mode OFF, cleared the global weather in {}", level.dimension().location());
            }
        }
        // Vanilla starts rain when rainTime counts down to 0 while clear. Push it back, so only
        // /weather rain|thunder can start global weather.
        if (cycle && !data.isRaining() && data.getClearWeatherTime() <= 0 && data.getRainTime() <= 1) {
            data.setRainTime(ServerLevel.RAIN_DELAY.sample(random));
        }
    }

    // ---- natural spawning ---------------------------------------------------------------------

    /** One point per active area: a random non-spectator player in each {@link SpawnRules#REGION_SIZE} square. */
    List<Vec3> activeAnchors() {
        List<ServerPlayer> players = level.players();
        if (players.isEmpty()) return List.of();
        Long2ObjectOpenHashMap<List<ServerPlayer>> regions = new Long2ObjectOpenHashMap<>();
        for (ServerPlayer p : players) {
            if (p.isSpectator()) continue;
            long key = CellIndex.key(Math.floorDiv(Mth.floor(p.getX()), SpawnRules.REGION_SIZE),
                    Math.floorDiv(Mth.floor(p.getZ()), SpawnRules.REGION_SIZE));
            regions.computeIfAbsent(key, k -> new ArrayList<>(1)).add(p);
        }
        List<Vec3> anchors = new ArrayList<>(regions.size());
        for (List<ServerPlayer> group : regions.values()) {
            anchors.add(group.get(random.nextInt(group.size())).position());
        }
        return anchors;
    }

    /**
     * One spawn check around the given anchors (normally one per active area). Returns how many
     * cells started. Public for tests, which run many checks with their own anchors.
     */
    public int spawnCheck(List<Vec3> anchors) {
        if (anchors.isEmpty() || isCalm()) return 0;
        int started = 0;
        for (WeatherType type : Weathers.types()) {
            SpawnRules rules = type.spawns();
            if (rules == null || rules.perDay() <= 0 || !rules.allowsDimension(level)) continue;
            double chance = rules.chancePerCheck();
            for (Vec3 anchor : anchors) {
                int tries = (int) chance + (random.nextDouble() < chance - Math.floor(chance) ? 1 : 0);
                for (int t = 0; t < tries; t++) {
                    if (trySpawn(type, rules, anchor) != null) started++;
                }
            }
        }
        return started;
    }

    private @Nullable CellImpl trySpawn(WeatherType type, SpawnRules rules, Vec3 anchor) {
        double angle = random.nextDouble() * Math.PI * 2;
        double dist;
        // a far roll (0.1.38): anywhere in the ring out to farDistance, evenly over its area, loaded or not
        boolean far = rules.farDistance() > rules.maxDistance() && random.nextDouble() < rules.farShare();
        if (far) {
            double in = rules.maxDistance(), out = rules.farDistance();
            dist = Math.sqrt(in * in + random.nextDouble() * (out * out - in * in));
        } else {
            dist = rules.minDistance() + random.nextDouble() * (rules.maxDistance() - rules.minDistance());
        }
        int bx = Mth.floor(anchor.x + Math.cos(angle) * dist), bz = Mth.floor(anchor.z + Math.sin(angle) * dist);
        int live = 0;
        double spacing = rules.minSpacing() >= 0 ? rules.minSpacing() : type.maxRadius() * 2.0;
        double x = bx + 0.5, z = bz + 0.5;
        for (CellImpl c : cells) {
            if (c.type != type || c.ending) continue;
            live++;
            double dx = c.x - x, dz = c.z - z;
            if (dx * dx + dz * dz < spacing * spacing) return null;
        }
        if (live >= rules.maxPerDimension()) return null;
        // a chunk loaded right now, never one that is still on its way in (reading it would wait for it); a far roll
        // reads an unloaded point from the world generator instead
        net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource().getChunkNow(bx >> 4, bz >> 4);
        if (chunk == null && !far) return null;
        // unloaded: the surface is sea level, or the generator's base height for a type that rules on surface heights
        // (3.3 ms a column in a noise world, measured: only then, and only for a point whose biome may pass)
        int surfaceY;
        if (chunk != null) {
            surfaceY = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, bx & 15, bz & 15) + 1;
        } else if (rules.rulesOnSurface()) {
            if (!rules.allowsBiome(SpawnRules.biomeAt(level, new BlockPos(bx, level.getSeaLevel(), bz)))) return null;
            surfaceY = SpawnRules.surfaceAt(level, bx, bz);
        } else {
            surfaceY = level.getSeaLevel() + 1;
        }
        if (surfaceY == Integer.MIN_VALUE || !rules.allowsSurface(surfaceY)) return null;
        BlockPos surface = new BlockPos(bx, surfaceY, bz);
        Holder<Biome> biome = chunk != null ? level.getBiome(surface) : SpawnRules.biomeAt(level, surface);
        if (!rules.allowsBiome(biome)) return null;
        if (!rules.allows(level, surface, random)) return null;
        return spawn(CellSpec.of(type).at(x, z), WeatherEvent.Cause.NATURAL);
    }

    // ---- saving -------------------------------------------------------------------------------

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putLong("NextId", nextId);
        if (calmUntil != Long.MIN_VALUE) tag.putLong("CalmUntil", calmUntil);
        ListTag list = new ListTag();
        for (CellImpl c : cells) list.add(c.save());
        tag.put("Cells", list);
        return tag;
    }

    static LevelWeather load(ServerLevel level, CompoundTag tag) {
        LevelWeather lw = new LevelWeather(level);
        lw.readFrom(tag);
        return lw;
    }

    /** Replaces this state with what {@code tag} holds (loading, and the save/reload test). */
    public void readFrom(CompoundTag tag) {
        clearNow();
        nextId = Math.max(1, tag.getLong("NextId"));
        calmUntil = tag.contains("CalmUntil") ? tag.getLong("CalmUntil") : Long.MIN_VALUE;
        ListTag list = tag.getList("Cells", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag ct = list.getCompound(i);
            ResourceLocation typeId = CellImpl.savedType(ct);
            WeatherType type = typeId == null ? null : Weathers.type(typeId).orElse(null);
            if (type == null) {
                Camafy.LOGGER.warn("Weather: dropping a saved cell of unknown type '{}' in {} (was its mod removed?)", ct.getString("Type"), level.dimension().location());
                continue;
            }
            CellImpl c = CellImpl.load(this, type, ct);
            cells.add(c);
            byId.put(c.id, c);
            nextId = Math.max(nextId, c.id + 1);
        }
        count = cells.size();
        reindex = true;
        changed = true;
        rebuildIndexIfNeeded();
    }

    /** Detaches the state from its level (level unload). */
    public static void detach(ServerLevel level) {
        LevelWeatherSlot slot = WeatherHooks.slot(level);
        slot.source = null;
        slot.clearContext();
    }
}
