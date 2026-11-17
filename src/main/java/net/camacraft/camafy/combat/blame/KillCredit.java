package net.camacraft.camafy.combat.blame;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.command.CamafyCommands;
import net.camacraft.camafy.minigame.MatchPolicies;
import net.camacraft.camafy.npc.NpcLooks;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.MagmaBlock;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.WitherRoseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.annotation.Nullable;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Kill credit for hazards (patch {@code kill_credit}, 0.1.112): a player who places lava, lights a fire, drops sand or
 * an anvil on someone, breaks the ceiling a stalactite hangs from or the ground someone stands on, sets a trap of
 * cactus, berries, magma, wither roses, powder snow, pointed dripstone or water, or sets off TNT or a bed where beds
 * explode gets the kill when that hazard kills, with a death message of its own ("... by lava placed by ...").
 *
 * <p>How: when a player makes a hazard, a short record says who (a place, or the hazard's entity: a falling block, a
 * primed TNT; or the victim itself while it burns, freezes, withers or falls after the ground went). When a living
 * thing takes a hazard's damage with no attacker, {@code LivingEntity.hurt} asks {@link #onHurt}, which finds the
 * latest live record that fits and hands the hit on as a {@link BlamedDamageSource}: the same damage with the culprit
 * as its cause. The game then credits the kill as for a blow (kill credit, kill stats, advancements, the death event's
 * attacker for other mods, Game Start's kill events); the culprit's knockback is left out, as the hazard has none.
 *
 * <p>Not credited: the culprit itself (a self-kill stays one), a culprit no longer online, a kill the culprit could not
 * have made by hand ({@link MatchPolicies#canHarm}: Frontiers' Peaceful Zone, Game Start's rules; vanilla's team
 * friendly fire and the server's PvP switch), machines (Forge's fake players), and by default victims that aren't
 * players or player stand-ins (the NPCs and bodies of {@link NpcLooks}), so a mob farm's kills don't start dropping
 * player-only loot and XP ({@code victims: all} in the file changes that).
 *
 * <p>Settings in {@code config/camafy-killcredit.json} ({@link BlameConfig}); other mods blame a place or an entity
 * through {@link #blame(ServerLevel, BlockPos, Entity, String, int)} and {@link #blame(Entity, Entity, String, int)},
 * and hear each credited kill as a {@link BlamedKillEvent}. Off with the patch or {@code -Dcamafy.killCredit=false}.
 * Server side only; records expire by themselves and nothing scans the world.
 */
public final class KillCredit {
    public static final String PATCH = "kill_credit";
    public static final String FILE = "camafy-killcredit.json";

    public static final String LAVA = "lava", FIRE = "fire", WATER = "water", POWDER_SNOW = "powder_snow",
            CACTUS = "cactus", SWEET_BERRY_BUSH = "sweet_berry_bush", MAGMA = "magma", WITHER_ROSE = "wither_rose",
            POINTED_DRIPSTONE = "pointed_dripstone", FALLING = "falling", SUFFOCATION = "suffocation", TNT = "tnt",
            BED = "bed", RESPAWN_ANCHOR = "respawn_anchor", UNDERMINED = "undermined";
    /** Internal: a block a player broke above a stalactite or under a falling block (the falling kind's window). */
    static final String SUPPORT = "_support";

    private static final boolean SWITCH = !"false".equals(System.getProperty("camafy.killCredit"));
    private static final int MAX_SPOTS = 4096;
    private static final int HAZARD_TICKS = 30 * 20, BURN_TICKS = 20 * 20, FREEZE_TICKS = 15 * 20, UNDERMINED_GROUND = 20;

    private static volatile boolean on;
    private static volatile BlameConfig config = BlameConfig.DEFAULTS;
    private static volatile Map<ResourceLocation, Set<String>> extraDamage = Map.of();
    private static volatile Map<ResourceLocation, String> extraBlocks = Map.of();
    private static volatile String lastError = "";
    private static volatile Credit last;

    private static final Map<ResourceKey<Level>, List<Spot>> SPOTS = new ConcurrentHashMap<>();
    private static final Map<Entity, Mark> MARKS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final ThreadLocal<LivingEntity> BLAMED_HURT = new ThreadLocal<>();

    /** Who a hazard is blamed on: a player is found again by id (a respawned player is a new object), a body by reference. */
    record Culprit(UUID id, boolean player, WeakReference<Entity> ref) {
        static Culprit of(Entity e) {
            return new Culprit(e.getUUID(), e instanceof Player, new WeakReference<>(e));
        }

        @Nullable
        Entity resolve(MinecraftServer server) {
            if (player) return server.getPlayerList().getPlayer(id);
            Entity e = ref.get();
            return e != null && !e.isRemoved() ? e : null;
        }
    }

    /** A hazard made at a place. */
    record Spot(BlockPos pos, Culprit culprit, String kind, long made, long expires) {}

    /** A hazard carried by an entity (a falling block, primed TNT) or a victim's lasting state (burning, falling...). */
    record Mark(Culprit culprit, String kind, String message, long made, long expires) {}

    private record Found(Culprit culprit, String kind, String message) {}

    /** What a hazard's damage type answers to: places of these kinds, the victim's own mark, the hazard's entity. */
    private record Rule(Set<String> places, Set<String> victimKinds, boolean hazardEntity, @Nullable String message, boolean atSource) {}

    /** One credited kill, as the tests and {@code /killcredit status} read it. */
    public record Credit(UUID victim, String victimName, UUID culprit, String culpritName, String kind, String message,
                         String text, long gameTime) {}

    private static final Map<ResourceKey<DamageType>, Rule> RULES = new HashMap<>();

    static {
        rule(DamageTypes.LAVA, Set.of(LAVA), Set.of(UNDERMINED), false, "lava", false);
        rule(DamageTypes.IN_FIRE, Set.of(FIRE), Set.of(), false, "fire", false);
        rule(DamageTypes.ON_FIRE, Set.of(), Set.of(LAVA, FIRE), false, null, false);
        rule(DamageTypes.FALLING_BLOCK, Set.of(), Set.of(), true, null, false);
        rule(DamageTypes.FALLING_ANVIL, Set.of(), Set.of(), true, null, false);
        rule(DamageTypes.FALLING_STALACTITE, Set.of(), Set.of(), true, null, false);
        rule(DamageTypes.STALAGMITE, Set.of(POINTED_DRIPSTONE), Set.of(UNDERMINED), false, "stalagmite", false);
        rule(DamageTypes.FREEZE, Set.of(POWDER_SNOW), Set.of(POWDER_SNOW), false, "powder_snow", false);
        rule(DamageTypes.CACTUS, Set.of(CACTUS), Set.of(), false, "cactus", false);
        rule(DamageTypes.SWEET_BERRY_BUSH, Set.of(SWEET_BERRY_BUSH), Set.of(), false, "sweet_berry_bush", false);
        rule(DamageTypes.HOT_FLOOR, Set.of(MAGMA), Set.of(), false, "magma", false);
        rule(DamageTypes.WITHER, Set.of(), Set.of(WITHER_ROSE), false, "wither_rose", false);
        rule(DamageTypes.DROWN, Set.of(WATER), Set.of(), false, "water", false);
        rule(DamageTypes.IN_WALL, Set.of(SUFFOCATION), Set.of(), false, "suffocation", false);
        rule(DamageTypes.EXPLOSION, Set.of(), Set.of(), true, "tnt", false);
        rule(DamageTypes.BAD_RESPAWN_POINT, Set.of(BED, RESPAWN_ANCHOR), Set.of(), false, null, true);
        rule(DamageTypes.FALL, Set.of(), Set.of(UNDERMINED), false, "undermined_fall", false);
        rule(DamageTypes.FELL_OUT_OF_WORLD, Set.of(), Set.of(UNDERMINED), false, "undermined_void", false);
    }

    private static void rule(ResourceKey<DamageType> key, Set<String> places, Set<String> victimKinds, boolean entity,
                             @Nullable String message, boolean atSource) {
        RULES.put(key, new Rule(places, victimKinds, entity, message, atSource));
    }

    private KillCredit() {}

    // ---- the public API ---------------------------------------------------------------------------------------------

    /** Whether kill credit is working on this server (the patch is on and the switch isn't off). */
    public static boolean active() {
        return on;
    }

    /**
     * Blames a hazard made at {@code pos} on {@code culprit} for {@code ticks}: a victim of a damage type this kind
     * answers for, near that place, within that time, is credited to the culprit. {@code kind} is a built-in kind
     * ({@link #LAVA}, {@link #FIRE}, ...) or one the pack's file defines with its damage types.
     */
    public static void blame(ServerLevel level, BlockPos pos, Entity culprit, String kind, int ticks) {
        if (!on || level == null || pos == null || culprit == null || kind == null || !culpritCounts(culprit)) return;
        addSpot(level, pos, Culprit.of(culprit), kind, Math.max(1, ticks));
    }

    /**
     * Blames an entity that hurts (a projectile of a mod's trap, a falling block it spawned) on {@code culprit}, or a
     * victim's lasting state ({@link #UNDERMINED}, {@link #LAVA} while it burns) for {@code ticks}.
     */
    public static void blame(Entity hazardOrVictim, Entity culprit, String kind, int ticks) {
        if (!on || hazardOrVictim == null || culprit == null || kind == null || !culpritCounts(culprit)) return;
        long now = hazardOrVictim.level().getGameTime();
        MARKS.put(hazardOrVictim, new Mark(Culprit.of(culprit), kind, kind, now, now + Math.max(1, ticks)));
    }

    /** The culprit a damage source was blamed on, or null for any other source. */
    @Nullable
    public static Entity culprit(DamageSource source) {
        return source instanceof BlamedDamageSource blamed ? blamed.culprit() : null;
    }

    /** The last credited kill on this server (null before the first). */
    @Nullable
    public static Credit lastCredited() {
        return last;
    }

    /** Whether every living victim counts, or only players and their stand-ins ({@code victims} in the file). */
    public static boolean allVictims() {
        return config.allVictims;
    }

    /** Counts every living victim or only players and their stand-ins, until the file is read again. */
    public static void setAllVictims(boolean all) {
        config = config.withAllVictims(all);
    }

    // ---- the hit ----------------------------------------------------------------------------------------------------

    /** From {@code LivingEntity.hurt}: the source the hit goes on with (the original, or the blamed one). */
    public static DamageSource onHurt(LivingEntity victim, DamageSource source) {
        if (!on || source instanceof BlamedDamageSource || source.getEntity() instanceof LivingEntity) return source;
        if (!(victim.level() instanceof ServerLevel level)) return source;
        ResourceKey<DamageType> key = source.typeHolder().unwrapKey().orElse(null);
        if (key == null) return source;
        Rule rule = RULES.get(key);
        Set<String> extra = extraDamage.get(key.location());
        if (rule == null && extra == null) return source;
        BlameConfig cfg = config;
        if (!victimCounts(victim, cfg)) return traced(victim, key, "victim doesn't count", source);
        long now = level.getGameTime();
        Found found = find(level, victim, source, key, rule, extra, cfg, now);
        if (found == null) return traced(victim, key, "no blame fits", source);
        Entity culprit = found.culprit().resolve(level.getServer());
        if (culprit == null) return traced(victim, key, "culprit " + found.culprit().id() + " not online", source);
        if (culprit == victim || culprit.getUUID().equals(victim.getUUID())) return traced(victim, key, "self", source);
        if (!culpritCounts(culprit)) return traced(victim, key, "culprit doesn't count", source);
        if (!MatchPolicies.canHarm(culprit, victim)) return traced(victim, key, "MatchPolicies refuse", source);
        if (victim instanceof Player vp && culprit instanceof Player cp && !vp.canHarmPlayer(cp)) return traced(victim, key, "friendly fire or PvP off", source);
        traced(victim, key, "blamed on " + culprit.getName().getString() + " (" + found.kind() + ", " + found.message() + ")", source);
        // a hazard that leaves the victim burning or frozen keeps the blame for what follows
        if (key == DamageTypes.LAVA || key == DamageTypes.IN_FIRE) {
            MARKS.put(victim, new Mark(found.culprit(), key == DamageTypes.LAVA ? LAVA : FIRE, found.message(), now, now + BURN_TICKS));
        } else if (key == DamageTypes.FREEZE) {
            MARKS.put(victim, new Mark(found.culprit(), POWDER_SNOW, found.message(), now, now + FREEZE_TICKS));
        }
        BLAMED_HURT.set(victim);
        return new BlamedDamageSource(source, culprit, found.kind(), found.message());
    }

    /** {@code -Dcamafy.killCreditTrace=true} (read each time): every hazard hit's decision in the log. */
    private static DamageSource traced(LivingEntity victim, ResourceKey<DamageType> key, String why, DamageSource source) {
        if (Boolean.getBoolean("camafy.killCreditTrace")) {
            Camafy.LOGGER.info("[Camafy] kill credit trace: {} hurt by {} at {}: {}", victim.getName().getString(), key.location(), victim.blockPosition().toShortString(), why);
        }
        return source;
    }

    /** From the end of {@code LivingEntity.hurt}: the blamed hit is over. */
    public static void hurtDone(LivingEntity victim) {
        if (BLAMED_HURT.get() == victim) BLAMED_HURT.remove();
    }

    @Nullable
    private static Found find(ServerLevel level, LivingEntity victim, DamageSource source, ResourceKey<DamageType> key,
                              @Nullable Rule rule, @Nullable Set<String> extra, BlameConfig cfg, long now) {
        if (rule != null && rule.hazardEntity() && source.getDirectEntity() != null) {
            Mark m = live(MARKS.get(source.getDirectEntity()), now);
            if (m != null && cfg.enabled(m.kind())) return new Found(m.culprit(), m.kind(), m.message());
        }
        if (rule != null && !rule.victimKinds().isEmpty()) {
            Mark m = live(MARKS.get(victim), now);
            if (m != null && rule.victimKinds().contains(m.kind()) && cfg.enabled(m.kind())) {
                String message = m.kind().equals(UNDERMINED) ? underminedMessage(key) : m.message();
                return new Found(m.culprit(), m.kind(), message);
            }
        }
        Set<String> kinds;
        if (rule == null) kinds = extra;
        else if (extra == null) kinds = rule.places();
        else {
            kinds = new HashSet<>(rule.places());
            kinds.addAll(extra);
        }
        if (kinds == null || kinds.isEmpty()) return null;
        Vec3 center = rule != null && rule.atSource() ? source.getSourcePosition() : null;
        Spot s = nearest(level, victim.blockPosition(), center, kinds, cfg, now);
        if (s == null) return null;
        String message = rule != null && rule.message() != null && rule.places().contains(s.kind()) ? rule.message() : s.kind();
        return new Found(s.culprit(), s.kind(), message);
    }

    private static String underminedMessage(ResourceKey<DamageType> key) {
        if (key == DamageTypes.FELL_OUT_OF_WORLD) return "undermined_void";
        if (key == DamageTypes.LAVA) return "undermined_lava";
        return "undermined_fall";
    }

    @Nullable
    private static Mark live(@Nullable Mark m, long now) {
        return m != null && m.expires() >= now ? m : null;
    }

    /** The latest live spot of one of these kinds that reaches {@code at} (or {@code center}, an explosion's). */
    @Nullable
    private static Spot nearest(ServerLevel level, BlockPos at, @Nullable Vec3 center, Set<String> kinds, BlameConfig cfg, long now) {
        List<Spot> list = SPOTS.get(level.dimension());
        if (list == null) return null;
        Spot best = null;
        synchronized (list) {
            for (Spot s : list) {
                if (s.expires() < now || !kinds.contains(s.kind()) || !cfg.enabled(s.kind())) continue;
                BlameConfig.Kind k = cfg.kind(s.kind());
                int r = k == null ? 1 : k.radius();
                if (center != null) {
                    if (Vec3.atCenterOf(s.pos()).distanceTo(center) > r + 1.5) continue;
                } else {
                    int dx = Math.abs(at.getX() - s.pos().getX()), dz = Math.abs(at.getZ() - s.pos().getZ());
                    int dy = at.getY() - s.pos().getY();
                    if (Math.max(dx, dz) > r || dy > up(s.kind()) || dy < -down(s.kind(), r)) continue;
                }
                if (best == null || s.made() >= best.made()) best = s;
            }
        }
        return best;
    }

    /** How far above where it was made a victim may be (fire climbs; a magma block is under the feet). */
    private static int up(String kind) {
        return switch (kind) {
            case LAVA, WATER -> 1;
            case FIRE -> 3;
            default -> 2;
        };
    }

    /** How far below (lava and water run down). */
    private static int down(String kind, int radius) {
        return switch (kind) {
            case LAVA, WATER -> 24;
            case FIRE -> 3;
            default -> radius + 2;
        };
    }

    // ---- who counts -------------------------------------------------------------------------------------------------

    static boolean victimCounts(LivingEntity victim, BlameConfig cfg) {
        if (victim instanceof FakePlayer) return false;
        return cfg.allVictims || victim instanceof Player || NpcLooks.shown(victim);
    }

    static boolean culpritCounts(Entity culprit) {
        if (culprit instanceof FakePlayer) return false;
        if (culprit instanceof Player p) return !p.isSpectator();
        return NpcLooks.shown(culprit);
    }

    // ---- recording --------------------------------------------------------------------------------------------------

    private static void addSpot(ServerLevel level, BlockPos pos, Culprit culprit, String kind, int ticks) {
        long now = level.getGameTime();
        if (Boolean.getBoolean("camafy.killCreditTrace")) Camafy.LOGGER.info("[Camafy] kill credit trace: {} at {} blamed on {} for {} ticks", kind, pos.toShortString(), culprit.id(), ticks);
        List<Spot> list = SPOTS.computeIfAbsent(level.dimension(), d -> new ArrayList<>());
        synchronized (list) {
            if (list.size() >= 64) list.removeIf(s -> s.expires() < now);
            if (list.size() >= MAX_SPOTS) list.remove(0);
            list.add(new Spot(pos.immutable(), culprit, kind, now, now + ticks));
        }
    }

    private static void spot(ServerLevel level, BlockPos pos, Entity culprit, String kind) {
        BlameConfig.Kind k = config.kind(SUPPORT.equals(kind) ? FALLING : kind);
        if (k == null || !k.enabled()) return;
        addSpot(level, pos, Culprit.of(culprit), kind, k.ticks());
    }

    /** The kind a placed block makes, or null. */
    @Nullable
    static String kindOf(BlockState state) {
        Block block = state.getBlock();
        String extra = extraBlocks.get(BuiltInRegistries.BLOCK.getKey(block));
        if (extra != null) return extra;
        if (block instanceof FallingBlock) return FALLING;
        if (block instanceof PointedDripstoneBlock) return POINTED_DRIPSTONE;
        if (block instanceof CactusBlock) return CACTUS;
        if (block instanceof SweetBerryBushBlock) return SWEET_BERRY_BUSH;
        if (block instanceof MagmaBlock) return MAGMA;
        if (block instanceof WitherRoseBlock) return WITHER_ROSE;
        if (block instanceof TntBlock) return TNT;
        if (block instanceof PowderSnowBlock) return POWDER_SNOW;
        if (block instanceof BaseFireBlock) return FIRE;
        return null;
    }

    private static void onPlace(BlockEvent.EntityPlaceEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level) || e.getEntity() == null || !culpritCounts(e.getEntity())) return;
        String kind = kindOf(e.getPlacedBlock());
        if (kind != null) spot(level, e.getPos(), e.getEntity(), kind);
    }

    private static void onUseItem(PlayerInteractEvent.RightClickItem e) {
        if (!(e.getLevel() instanceof ServerLevel level) || !culpritCounts(e.getEntity())) return;
        if (!(e.getItemStack().getItem() instanceof BucketItem bucket)) return;
        String kind = bucket.getFluid().is(FluidTags.LAVA) ? LAVA : bucket.getFluid().is(FluidTags.WATER) ? WATER : null;
        if (kind == null) return;
        Player player = e.getEntity();
        HitResult hit = player.pick(player.getBlockReach(), 1.0f, false);
        if (!(hit instanceof BlockHitResult block) || hit.getType() != HitResult.Type.BLOCK) return;
        spot(level, block.getBlockPos(), player, kind);
        spot(level, block.getBlockPos().relative(block.getDirection()), player, kind);
    }

    private static void onUseOnBlock(PlayerInteractEvent.RightClickBlock e) {
        if (!(e.getLevel() instanceof ServerLevel level) || !culpritCounts(e.getEntity())) return;
        ItemStack stack = e.getItemStack();
        BlockPos pos = e.getPos();
        Direction face = e.getFace();
        if (stack.is(Items.FLINT_AND_STEEL) || stack.is(Items.FIRE_CHARGE)) {
            spot(level, pos, e.getEntity(), FIRE);
            if (face != null) spot(level, pos.relative(face), e.getEntity(), FIRE);
            return;
        }
        if (!level.isLoaded(pos)) return;
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof BedBlock && !level.dimensionType().bedWorks()) {
            spot(level, pos, e.getEntity(), BED);
        } else if (state.getBlock() instanceof RespawnAnchorBlock && !RespawnAnchorBlock.canSetSpawn(level)) {
            int charge = state.getValue(RespawnAnchorBlock.CHARGE);
            boolean charging = stack.is(Items.GLOWSTONE) && charge < RespawnAnchorBlock.MAX_CHARGES;
            if (charge > 0 && !charging) spot(level, pos, e.getEntity(), RESPAWN_ANCHOR);
        }
    }

    private static void onBreak(BlockEvent.BreakEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level) || e.getPlayer() == null || !culpritCounts(e.getPlayer())) return;
        BlockPos pos = e.getPos();
        // a falling block above or a stalactite below now falls: blamed on whoever took its support
        if (level.getBlockState(pos.above()).getBlock() instanceof FallingBlock
                || level.getBlockState(pos.below()).getBlock() instanceof PointedDripstoneBlock) {
            spot(level, pos, e.getPlayer(), SUPPORT);
        }
        // whoever stood on it falls: their fall is blamed on the breaker
        BlameConfig cfg = config;
        BlameConfig.Kind k = cfg.kind(UNDERMINED);
        if (k == null || !k.enabled()) return;
        AABB top = new AABB(pos.getX(), pos.getY() + 1, pos.getZ(), pos.getX() + 1, pos.getY() + 1.25, pos.getZ() + 1);
        long now = level.getGameTime();
        for (LivingEntity standing : level.getEntitiesOfClass(LivingEntity.class, top)) {
            if (standing == e.getPlayer() || !standing.onGround() || !victimCounts(standing, cfg)) continue;
            if (standing.getBoundingBox().minY > pos.getY() + 1.05) continue;
            MARKS.put(standing, new Mark(Culprit.of(e.getPlayer()), UNDERMINED, "undermined_fall", now, now + k.ticks()));
        }
    }

    private static void onJoin(EntityJoinLevelEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level) || e.loadedFromDisk()) return;
        Entity entity = e.getEntity();
        long now = level.getGameTime();
        if (entity instanceof FallingBlockEntity falling) {
            if (!config.enabled(FALLING)) return;
            BlockPos at = falling.blockPosition();
            Spot best = null;
            List<Spot> list = SPOTS.get(level.dimension());
            if (list == null) return;
            synchronized (list) {
                for (Spot s : list) {
                    if (s.expires() < now) continue;
                    boolean here = (s.kind().equals(FALLING) || s.kind().equals(POINTED_DRIPSTONE)) && s.pos().equals(at);
                    boolean support = s.kind().equals(SUPPORT) && s.pos().getX() == at.getX() && s.pos().getZ() == at.getZ()
                            && Math.abs(s.pos().getY() - at.getY()) <= 32;
                    if ((here || support) && (best == null || s.made() >= best.made())) best = s;
                }
            }
            if (best == null) return;
            Block block = falling.getBlockState().getBlock();
            String message = block instanceof AnvilBlock ? "falling_anvil"
                    : block instanceof PointedDripstoneBlock ? "falling_stalactite" : "falling_block";
            MARKS.put(falling, new Mark(best.culprit(), FALLING, message, now, now + HAZARD_TICKS));
            if (Boolean.getBoolean("camafy.killCreditTrace")) Camafy.LOGGER.info("[Camafy] kill credit trace: {} falling from {} blamed", message, at.toShortString());
        } else if (entity instanceof PrimedTnt tnt && tnt.getOwner() == null) {
            if (!config.enabled(TNT)) return;
            Spot s = nearest(level, tnt.blockPosition(), null, Set.of(TNT), config, now);
            if (s != null) MARKS.put(tnt, new Mark(s.culprit(), TNT, "tnt", now, now + HAZARD_TICKS));
            if (Boolean.getBoolean("camafy.killCreditTrace")) Camafy.LOGGER.info("[Camafy] kill credit trace: primed TNT at {} {}", tnt.blockPosition().toShortString(), s != null ? "blamed" : "not blamed");
        }
    }

    private static void onLeave(EntityLeaveLevelEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level) || !(e.getEntity() instanceof FallingBlockEntity falling)) return;
        Mark m = live(MARKS.get(falling), level.getGameTime());
        if (m == null) return;
        BlameConfig.Kind k = config.kind(SUFFOCATION);
        if (k != null && k.enabled()) addSpot(level, falling.blockPosition(), m.culprit(), SUFFOCATION, k.ticks());
    }

    private static void onEffect(MobEffectEvent.Added e) {
        if (e.getEffectInstance().getEffect() != MobEffects.WITHER || e.getEffectSource() != null) return;
        LivingEntity victim = e.getEntity();
        if (!(victim.level() instanceof ServerLevel level) || !victimCounts(victim, config)) return;
        long now = level.getGameTime();
        Spot s = nearest(level, victim.blockPosition(), null, Set.of(WITHER_ROSE), config, now);
        if (s != null) {
            MARKS.put(victim, new Mark(s.culprit(), WITHER_ROSE, "wither_rose", now, now + e.getEffectInstance().getDuration() + 40));
        }
    }

    private static void onKnockBack(LivingKnockBackEvent e) {
        if (BLAMED_HURT.get() == e.getEntity()) e.setCanceled(true); // the hazard pushed nobody; neither does its maker
    }

    private static void onDeath(LivingDeathEvent e) {
        if (!(e.getSource() instanceof BlamedDamageSource blamed)) return;
        LivingEntity victim = e.getEntity();
        Entity culprit = blamed.culprit();
        String text = blamed.getLocalizedDeathMessage(victim).getString();
        last = new Credit(victim.getUUID(), nameOf(victim).getString(), culprit.getUUID(), nameOf(culprit).getString(),
                blamed.kind(), blamed.message(), text, victim.level().getGameTime());
        Camafy.LOGGER.info("[Camafy] kill credit: {} ({} {})", text, blamed.kind(), blamed.message());
        MinecraftForge.EVENT_BUS.post(new BlamedKillEvent(victim, culprit, blamed));
    }

    private static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || e.getServer().getTickCount() % 5 != 0) return;
        MinecraftServer server = e.getServer();
        synchronized (MARKS) {
            Iterator<Map.Entry<Entity, Mark>> it = MARKS.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Entity, Mark> entry = it.next();
                Entity entity = entry.getKey();
                Mark m = entry.getValue();
                long now = entity.level().getGameTime();
                if (entity.isRemoved() && !(entity instanceof Player)) {
                    it.remove();
                } else if (m.expires() < now) {
                    it.remove();
                } else if (m.kind().equals(UNDERMINED) && now - m.made() >= UNDERMINED_GROUND && entity.onGround()) {
                    it.remove(); // still standing (on the next block): the break didn't make it fall
                }
            }
        }
        if (server.getTickCount() % 200 == 0) {
            for (Map.Entry<ResourceKey<Level>, List<Spot>> entry : SPOTS.entrySet()) {
                ServerLevel level = server.getLevel(entry.getKey());
                if (level == null) continue;
                long now = level.getGameTime();
                List<Spot> list = entry.getValue();
                synchronized (list) {
                    list.removeIf(s -> s.expires() < now);
                }
            }
        }
    }

    // ---- death messages ---------------------------------------------------------------------------------------------

    private static final Map<String, String> ENGLISH = Map.ofEntries(
            Map.entry("lava", "%1$s was burned to a crisp by lava placed by %2$s"),
            Map.entry("fire", "%1$s was burned to death by a fire lit by %2$s"),
            Map.entry("water", "%1$s drowned in water placed by %2$s"),
            Map.entry("powder_snow", "%1$s froze to death in powder snow placed by %2$s"),
            Map.entry("cactus", "%1$s was pricked to death by a cactus placed by %2$s"),
            Map.entry("sweet_berry_bush", "%1$s was poked to death by a sweet berry bush planted by %2$s"),
            Map.entry("magma", "%1$s burned to death on a magma block placed by %2$s"),
            Map.entry("wither_rose", "%1$s withered away from a wither rose planted by %2$s"),
            Map.entry("stalagmite", "%1$s was impaled on pointed dripstone placed by %2$s"),
            Map.entry("falling_block", "%1$s was squashed by a falling block dropped by %2$s"),
            Map.entry("falling_anvil", "%1$s was squashed by a falling anvil dropped by %2$s"),
            Map.entry("falling_stalactite", "%1$s was skewered by a falling stalactite dropped by %2$s"),
            Map.entry("suffocation", "%1$s was buried alive by %2$s"),
            Map.entry("tnt", "%1$s was blown up by TNT placed by %2$s"),
            Map.entry("bed", "%1$s was blown up by a bed set off by %2$s"),
            Map.entry("respawn_anchor", "%1$s was blown up by a respawn anchor set off by %2$s"),
            Map.entry("undermined_fall", "%1$s fell to their death after %2$s broke the ground beneath them"),
            Map.entry("undermined_void", "%1$s fell out of the world after %2$s broke the ground beneath them"),
            Map.entry("undermined_lava", "%1$s fell into lava after %2$s broke the ground beneath them"));

    /**
     * How a victim or culprit is named in a message: a player or a named entity as the game names it; a body standing in
     * for a player (an NPC, a bot) by the player name it is drawn with, which its entity often lacks.
     */
    static Component nameOf(Entity entity) {
        if (entity instanceof Player || entity.hasCustomName()) return entity.getDisplayName();
        String shown = NpcLooks.profileName(entity);
        return shown != null && !shown.isBlank() ? Component.literal(shown) : entity.getDisplayName();
    }

    /** The death message for one of these, in the pack's wording when the file gives one. */
    static Component deathMessage(String message, Component victim, Component culprit) {
        String custom = config.messages.get(message);
        if (custom != null) return Component.translatableWithFallback("death.camafy.blame.custom." + message, custom, victim, culprit);
        String english = ENGLISH.getOrDefault(message, "%1$s was killed by a trap set by %2$s");
        return Component.translatableWithFallback("death.camafy.blame." + message, english, victim, culprit);
    }

    // ---- the file ---------------------------------------------------------------------------------------------------

    public static Path path() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE);
    }

    /** Reads the file (writing the default when there is none); "" or what went wrong. */
    public static synchronized String reload() {
        Path file = path();
        try {
            if (!Files.exists(file)) Files.writeString(file, BlameConfig.defaultFile(), StandardCharsets.UTF_8);
            BlameConfig read = BlameConfig.fromJsonText(Files.readString(file, StandardCharsets.UTF_8));
            use(read);
            lastError = "";
            Camafy.LOGGER.info("[Camafy] kill credit: {} ({})", read, on ? "on" : "off");
            return "";
        } catch (IOException | RuntimeException ex) {
            lastError = ex.getMessage() == null ? ex.toString() : ex.getMessage();
            Camafy.LOGGER.warn("[Camafy] kill credit: {} couldn't be read, the settings in force stay: {}", FILE, lastError);
            return lastError;
        }
    }

    private static void use(BlameConfig read) {
        Map<ResourceLocation, Set<String>> damage = new HashMap<>();
        Map<ResourceLocation, String> blocks = new HashMap<>();
        for (BlameConfig.Kind k : read.kinds.values()) {
            for (ResourceLocation id : k.damageTypes()) damage.computeIfAbsent(id, i -> new HashSet<>()).add(k.id());
            for (ResourceLocation id : k.blocks()) blocks.put(id, k.id());
        }
        extraDamage = Map.copyOf(damage);
        extraBlocks = Map.copyOf(blocks);
        config = read;
    }

    /** One line of state for {@code /killcredit status}. */
    public static String status() {
        int spots = 0;
        for (List<Spot> list : SPOTS.values()) {
            synchronized (list) {
                spots += list.size();
            }
        }
        Credit c = last;
        return (on ? "on" : "off (patch " + PATCH + (SWITCH ? "" : ", -Dcamafy.killCredit=false") + ")") + "; " + config
                + "; " + spots + " places and " + MARKS.size() + " entities blamed now"
                + (c == null ? "" : "; last credited: " + c.text())
                + (lastError.isEmpty() ? "" : "; " + FILE + ": " + lastError);
    }

    // ---- lifecycle --------------------------------------------------------------------------------------------------

    public static void init(IEventBus forge) {
        on = SWITCH && Patches.isOn(PATCH);
        CamafyCommands.add("killcredit", "kill credit for hazards players made: status, reload");
        forge.addListener((RegisterCommandsEvent e) -> KillCreditCommand.register(e.getDispatcher()));
        forge.addListener((ServerAboutToStartEvent e) -> reload());
        if (!on) return;
        forge.addListener(EventPriority.LOWEST, (BlockEvent.EntityPlaceEvent e) -> onPlace(e));
        forge.addListener(EventPriority.LOWEST, (PlayerInteractEvent.RightClickItem e) -> onUseItem(e));
        forge.addListener(EventPriority.LOWEST, (PlayerInteractEvent.RightClickBlock e) -> onUseOnBlock(e));
        forge.addListener(EventPriority.LOWEST, (BlockEvent.BreakEvent e) -> onBreak(e));
        forge.addListener(EventPriority.LOWEST, (EntityJoinLevelEvent e) -> onJoin(e));
        forge.addListener((EntityLeaveLevelEvent e) -> onLeave(e));
        forge.addListener(EventPriority.LOWEST, (MobEffectEvent.Added e) -> onEffect(e));
        forge.addListener(EventPriority.HIGH, (LivingKnockBackEvent e) -> onKnockBack(e));
        forge.addListener(EventPriority.LOWEST, (LivingDeathEvent e) -> onDeath(e));
        forge.addListener((TickEvent.ServerTickEvent e) -> onTick(e));
        forge.addListener((ServerStoppedEvent e) -> {
            SPOTS.clear();
            MARKS.clear();
            last = null;
        });
    }
}
