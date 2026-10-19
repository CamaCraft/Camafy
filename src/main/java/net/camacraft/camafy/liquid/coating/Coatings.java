package net.camacraft.camafy.liquid.coating;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.data.SavedDataUtil;
import net.camacraft.camafy.liquid.LiquidFire;
import net.camacraft.camafy.liquid.LiquidProperties;
import net.camacraft.camafy.liquid.Liquids;
import net.camacraft.camafy.minigame.MatchPolicies;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.function.Function;

/**
 * Coats: a body that has been in a liquid stays covered in it for a while, the liquid's own short status effect
 * ({@code liquids.coatings} in camafy-common.toml). What a coat does is the liquid's {@link LiquidProperties.Coat}:
 * a <b>flammable</b> coat (a fuel's) makes its body catch from any flame near it (fire, lava, a burning liquid, a
 * lit campfire, a torch: {@code #camafy:open_flames}; a burning entity), the further off the more flammable, and
 * burn longer, until the coat has burned away; a <b>wet</b> coat (water's, rain's) puts its body's fire out and
 * keeps it from catching, drying a little each time; and a coat's effects are held on a living entity while it
 * lasts. Vanilla water coats wet, lava nothing; a liquid mod declares its liquids' coats (Flow Fun!).
 *
 * <p><b>The rules.</b> A coat grows while its body is in the liquid, by how much of the body is under: a full coat
 * ({@link LiquidProperties.Coat#durationTicks()}) after about two seconds fully submerged, a short one after a dip.
 * Out of the liquid it runs down a tick each tick; burning, a flammable coat runs down four times as fast. A body
 * carries one coat: in another liquid that coats, the old coat is washed off first (four times as fast as the new
 * one would build) and then the new one builds; water and rain wash every other coat off that way and leave the
 * body wet. Living entities carry coats (not fish and squid, who are never dry), and Valkyrien Skies ships
 * ({@link #ofShip}; kept up by {@code compat.vs.ShipCoats}, read by {@code compat.vs.ShipFire}).
 *
 * <p>Server side: entities' coats are saved with them (persistent data {@value #TAG}), ships' with their level;
 * clients get entities' coats on {@code camafy:coat} for the drips they draw, and {@link #of} answers there too;
 * since 0.1.35 ships' coats as well ({@link #syncShips}; drips off a coated ship's undersides, {@link #ofShip} on a
 * client).
 *
 * @since 0.1.33
 */
public final class Coatings {
    /** The persistent-data key an entity's coat is saved under. */
    public static final String TAG = "camafy:coat";
    /** Blocks that are an open flame to a flammable coat (a block with a {@code lit} property only while lit). */
    public static final TagKey<Block> OPEN_FLAMES = TagKey.create(Registries.BLOCK, Camafy.id("open_flames"));

    /** Ticks between two looks at what an entity is in. */
    static final int LOOK_EVERY = 5;
    /** Ticks fully submerged that give a full coat. */
    static final int FULL_AFTER = 40;
    /** A different liquid washes a coat off this many times as fast as it builds its own. */
    static final int WASH = 4;
    /** A burning coat is used up this many times as fast. */
    static final int BURN_OFF = 4;
    /** Ticks a wet coat loses each time it puts its body out. */
    static final int DRY_PER_FIRE = 20;
    /** How much of a body counts as under in the rain. */
    static final double RAIN_SHARE = 0.3;

    /** Server side only (the server thread): the coated living entities. */
    private static final Map<LivingEntity, State> STATES = new WeakHashMap<>();
    @Nullable
    private static volatile Function<Entity, Coating> clientLookup;
    @Nullable
    private static volatile java.util.function.LongFunction<Coating> clientShipLookup;

    private static final class State {
        LiquidProperties liquid;
        int ticks, max, sinceSync;
        /** The ticks last sent to clients, which count down from there by themselves. */
        int sent;
        boolean wasBurning;

        State(LiquidProperties liquid, int ticks, int max) {
            this.liquid = liquid;
            this.ticks = ticks;
            this.max = max;
        }
    }

    private Coatings() {}

    /** Called once from Camafy's constructor. */
    public static void init() {
        CoatNet.register();
        MinecraftForge.EVENT_BUS.addListener(Coatings::onLivingTick);
        MinecraftForge.EVENT_BUS.addListener(Coatings::onJoin);
        MinecraftForge.EVENT_BUS.addListener(Coatings::onStartTracking);
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent e) -> resend(e.getEntity()));
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> resend(e.getEntity()));
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerRespawnEvent e) -> resend(e.getEntity()));
        MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> STATES.clear());
    }

    /** Called once by Camafy's client half: how {@link #of} answers for a client's entities. */
    public static void setClientLookup(Function<Entity, Coating> lookup) {
        clientLookup = lookup;
    }

    /**
     * Called once by Camafy's client half: how {@link #ofShip} answers for a client's ships.
     *
     * @since 0.1.35
     */
    public static void setClientShipLookup(java.util.function.LongFunction<Coating> lookup) {
        clientShipLookup = lookup;
    }

    /** Whether coats are switched on ({@code liquids.coatings}). */
    public static boolean enabled() {
        return CamafyConfig.liquidCoatings();
    }

    // ---- entities -------------------------------------------------------------------------------

    /** The coat the entity carries, on either side (a client knows what the server last sent it). */
    public static Optional<Coating> of(@Nullable Entity entity) {
        if (entity == null) return Optional.empty();
        if (entity.level().isClientSide) {
            Function<Entity, Coating> lookup = clientLookup;
            return lookup == null ? Optional.empty() : Optional.ofNullable(lookup.apply(entity));
        }
        State s = entity instanceof LivingEntity living ? STATES.get(living) : null;
        return s == null || s.ticks <= 0 ? Optional.empty() : Optional.of(new Coating(s.liquid, s.ticks, s.max));
    }

    /** Whether the entity carries a coat that burns. */
    public static boolean isFlammable(@Nullable Entity entity) {
        return of(entity).map(Coating::flammable).orElse(false);
    }

    /** Whether the entity carries a wet coat. */
    public static boolean isWet(@Nullable Entity entity) {
        return of(entity).map(Coating::wet).orElse(false);
    }

    /**
     * Coats a living entity with {@code liquid} for {@code ticks} (at most the liquid's full coat), replacing
     * whatever it carried: a splash, a thrown bottle. Server side; nothing happens for a liquid that doesn't coat.
     */
    public static void coat(LivingEntity entity, LiquidProperties liquid, int ticks) {
        if (entity.level().isClientSide || !enabled() || liquid == null || !liquid.coat().coats() || ticks <= 0) return;
        int max = liquid.coat().durationTicks();
        State s = STATES.get(entity);
        if (s == null) {
            s = new State(liquid, Math.min(max, ticks), max);
            STATES.put(entity, s);
        } else if (s.liquid.equals(liquid)) {
            s.ticks = Math.min(max, Math.max(s.ticks, ticks));
        } else {
            s.liquid = liquid;
            s.max = max;
            s.ticks = Math.min(max, ticks);
            s.wasBurning = false;
        }
        changed(entity, s);
    }

    /** Takes the entity's coat off. Server side. */
    public static void clear(@Nullable Entity entity) {
        if (!(entity instanceof LivingEntity living) || entity.level().isClientSide) return;
        State s = STATES.get(living);
        if (s != null) drop(living);
    }

    private static void onLivingTick(LivingEvent.LivingTickEvent event) {
        LivingEntity e = event.getEntity();
        if (!(e.level() instanceof ServerLevel level)) return;
        boolean look = (e.tickCount + e.getId()) % LOOK_EVERY == 0;
        // nothing is coated anywhere and this isn't one of the entity's look ticks: nothing to do, and no hashed map
        // lookup for it (this ran a WeakHashMap get for every living entity every tick, 2026-10-17)
        if (!look && STATES.isEmpty()) return;
        State s = STATES.get(e);
        if (s == null && !look) return;
        if (!enabled() || e.isSpectator() || !e.isAlive()) {
            if (s != null) drop(e);
            return;
        }
        if (look) s = look(level, e, s);
        if (s != null) tick(level, e, s, look);
    }

    /** What the entity is in now, and what that does to its coat. */
    @Nullable
    private static State look(ServerLevel level, LivingEntity e, @Nullable State s) {
        if (e instanceof WaterAnimal) return s; // never dry: nothing to follow
        LiquidProperties in = null;
        double share = 0.0;
        BlockPos at = BlockPos.containing(e.getX(), e.getY() + 0.1, e.getZ());
        FluidState fluid = level.getFluidState(at);
        if (fluid.isEmpty()) {
            at = BlockPos.containing(e.getX(), e.getY() + e.getBbHeight() * 0.5, e.getZ());
            fluid = level.getFluidState(at);
        }
        if (!fluid.isEmpty()) {
            in = Liquids.of(fluid).orElse(null);
            double height = e.getFluidTypeHeight(fluid.getFluidType());
            if (!(height > 0.0)) height = fluid.getHeight(level, at);
            share = Mth.clamp(height / Math.max(0.1, e.getBbHeight()), 0.15, 1.0);
        } else if (level.isRaining() && level.isRainingAt(BlockPos.containing(e.getX(), e.getBoundingBox().maxY, e.getZ()))) {
            in = Liquids.WATER;
            share = RAIN_SHARE;
        }
        if (in == null || !in.coat().coats()) return s;
        int max = in.coat().durationTicks();
        int gain = Math.max(1, (int) Math.round(max * share * LOOK_EVERY / (double) FULL_AFTER));
        if (s == null) {
            s = new State(in, Math.min(max, gain + LOOK_EVERY), max);
            STATES.put(e, s);
            changed(e, s);
        } else if (s.liquid.equals(in)) {
            s.ticks = Math.min(max, s.ticks + gain + LOOK_EVERY); // + what it runs down until the next look
        } else {
            // another liquid: the old coat is washed off first, then the new one builds
            s.ticks -= Math.max(1, (int) Math.round(s.max * share * LOOK_EVERY * WASH / (double) FULL_AFTER));
            if (s.ticks <= 0) {
                s.liquid = in;
                s.max = max;
                s.ticks = Math.min(max, gain + LOOK_EVERY);
                s.wasBurning = false;
                changed(e, s);
            }
        }
        return s;
    }

    private static void tick(ServerLevel level, LivingEntity e, State s, boolean look) {
        LiquidProperties.Coat coat = s.liquid.coat();
        s.ticks--;
        boolean burning = e.isOnFire();
        // a player fire can't hurt (creative) is never set alight by its coat, as a burning ship doesn't
        // (ShipFire.burnEntities); vanilla caps its fire at one tick anyway, and here that tick runs out within the same
        // tick (this runs before the player's fire countdown), so it only keeps the coat from burning off for nothing
        boolean fireCantHurt = e instanceof net.minecraft.world.entity.player.Player player && player.getAbilities().invulnerable;
        if (coat.burns() && !e.fireImmune() && !fireCantHurt) {
            int seconds = 4 + coat.flammability() / 5;
            if (burning) {
                if (!s.wasBurning && e.getRemainingFireTicks() < seconds * 20) e.setRemainingFireTicks(seconds * 20);
                s.ticks -= BURN_OFF - 1; // the coat burns away
                if (s.ticks > 0 && e.getRemainingFireTicks() < 40) e.setRemainingFireTicks(40); // and burns until it has
            } else if (look && !e.isInWaterRainOrBubble() && flameNear(level, e, flameReach(coat.flammability()))) {
                e.setSecondsOnFire(seconds);
                burning = true;
            }
        } else if (coat.wet() && burning && !e.isInLava()) {
            e.clearFire();
            s.ticks -= DRY_PER_FIRE;
            level.playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.GENERIC_EXTINGUISH_FIRE, e.getSoundSource(),
                    0.4F, 1.6F + level.getRandom().nextFloat() * 0.4F);
            burning = false;
        }
        s.wasBurning = burning;
        if (!coat.effects().isEmpty() && (e.tickCount + e.getId()) % 20 == 0) hold(e, coat);
        if (s.ticks <= 0) {
            drop(e);
        } else if (++s.sinceSync >= 100 || Math.abs(s.ticks - (s.sent - s.sinceSync)) > Math.max(40, s.max / 4)) {
            // every five seconds, and when the coat has grown (still in the liquid) or shrunk (burning off) away from
            // what clients count down to
            changed(e, s);
        } else if (s.sinceSync % 40 == 0) {
            save(e, s);
        }
    }

    /** The coat's effects, kept up while it lasts. */
    private static void hold(LivingEntity e, LiquidProperties.Coat coat) {
        for (LiquidProperties.EffectSpec spec : coat.effects()) {
            MobEffect effect = BuiltInRegistries.MOB_EFFECT.get(spec.effect());
            if (effect == null) continue;
            e.addEffect(new MobEffectInstance(effect, Math.max(40, spec.durationTicks()), spec.amplifier(), true, false, true));
        }
    }

    /**
     * How far (blocks) a flame reaches a flammable coat of this flammability: half a block, and a block for every 40
     * points (gasoline's 60: two blocks). An entity catches from a flame block whose cell meets its box grown by this,
     * a ship from one this far from its blocks.
     *
     * @since 0.1.35
     */
    public static double flameReach(int flammability) {
        return 0.5 + Math.max(0, flammability) / 40.0;
    }

    /**
     * Whether a flame is within {@code reach} blocks of the entity's box: an open flame block, or a burning entity
     * that may harm it (a match's rules: {@link MatchPolicies#canHarm}).
     */
    private static boolean flameNear(ServerLevel level, LivingEntity e, double reach) {
        AABB box = e.getBoundingBox().inflate(reach);
        BlockPos min = BlockPos.containing(box.minX, box.minY, box.minZ), max = BlockPos.containing(box.maxX, box.maxY, box.maxZ);
        for (BlockPos p : BlockPos.betweenClosed(min, max)) {
            if (!level.isLoaded(p)) continue;
            if (isFlame(level.getBlockState(p))) return true;
        }
        return !level.getEntities(e, box, other -> other.isAlive() && other.isOnFire() && MatchPolicies.canHarm(other, e)).isEmpty();
    }

    /** Whether the block is an open flame: fire, lava, a burning liquid, or a (lit) block of {@link #OPEN_FLAMES}. */
    public static boolean isFlame(BlockState state) {
        if (state.isAir()) return false;
        if (state.getBlock() instanceof BaseFireBlock || LiquidFire.isBurning(state)) return true;
        if (!state.getFluidState().isEmpty() && state.getFluidState().is(FluidTags.LAVA)) return true;
        if (!state.is(OPEN_FLAMES)) return false;
        return !state.hasProperty(BlockStateProperties.LIT) || state.getValue(BlockStateProperties.LIT);
    }

    private static void changed(LivingEntity e, State s) {
        s.sinceSync = 0;
        s.sent = s.ticks;
        save(e, s);
        CoatNet.send(e, s.liquid.id().toString(), s.ticks, s.max);
    }

    private static void save(LivingEntity e, State s) {
        CompoundTag tag = new CompoundTag();
        tag.putString("liquid", s.liquid.id().toString());
        tag.putInt("ticks", s.ticks);
        tag.putInt("max", s.max);
        e.getPersistentData().put(TAG, tag);
    }

    private static void drop(LivingEntity e) {
        STATES.remove(e);
        e.getPersistentData().remove(TAG);
        CoatNet.send(e, "", 0, 0);
    }

    private static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || !(event.getEntity() instanceof LivingEntity e)) return;
        if (STATES.containsKey(e)) return;
        CompoundTag data = e.getPersistentData();
        if (!data.contains(TAG, Tag.TAG_COMPOUND)) return;
        CompoundTag tag = data.getCompound(TAG);
        ResourceLocation id = ResourceLocation.tryParse(tag.getString("liquid"));
        LiquidProperties liquid = id == null ? null : Liquids.get(id).orElse(null);
        int ticks = tag.getInt("ticks");
        if (liquid == null || !liquid.coat().coats() || ticks <= 0) {
            data.remove(TAG);
            return;
        }
        STATES.put(e, new State(liquid, ticks, Math.max(ticks, tag.getInt("max"))));
    }

    private static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(event.getTarget() instanceof LivingEntity target)) return;
        State s = STATES.get(target);
        if (s != null) CoatNet.sendTo(player, target, s.liquid.id().toString(), s.ticks, s.max);
    }

    /** A player's own coat again, and its level's ship coats (its client forgot them: a login, another dimension, a respawn). */
    private static void resend(Entity entity) {
        if (!(entity instanceof ServerPlayer player)) return;
        State s = STATES.get(player);
        if (s != null) CoatNet.sendTo(player, player, s.liquid.id().toString(), s.ticks, s.max);
        if (enabled() && player.level() instanceof ServerLevel level) {
            ShipData data = shipData(level);
            if (!data.coats.isEmpty()) CoatNet.sendShipsTo(player, shipMessage(data));
        }
    }

    // ---- ships ----------------------------------------------------------------------------------

    /**
     * The coat a Valkyrien Skies ship carries, on either side (a client knows what the server last sent it on
     * {@code camafy:coat}, since 0.1.35; before, empty on a client).
     */
    public static Optional<Coating> ofShip(@Nullable Level level, long shipId) {
        if (level != null && level.isClientSide) {
            java.util.function.LongFunction<Coating> lookup = clientShipLookup;
            return lookup == null ? Optional.empty() : Optional.ofNullable(lookup.apply(shipId));
        }
        if (!(level instanceof ServerLevel server)) return Optional.empty();
        ShipCoat c = shipData(server).coats.get(shipId);
        if (c == null || c.ticks <= 0) return Optional.empty();
        LiquidProperties liquid = Liquids.get(c.liquid).orElse(null);
        return liquid == null ? Optional.empty() : Optional.of(new Coating(liquid, c.ticks, c.max));
    }

    /** Coats a ship with {@code liquid} for {@code ticks} (at most its full coat), replacing what it carried. */
    public static void coatShip(ServerLevel level, long shipId, LiquidProperties liquid, int ticks) {
        if (!enabled() || liquid == null || !liquid.coat().coats() || ticks <= 0) return;
        ShipData data = shipData(level);
        int max = liquid.coat().durationTicks();
        data.coats.put(shipId, new ShipCoat(liquid.id(), Math.min(max, ticks), max));
        data.setDirty();
    }

    /** Takes a ship's coat off. */
    public static void clearShip(ServerLevel level, long shipId) {
        ShipData data = shipData(level);
        if (data.coats.remove(shipId) != null) data.setDirty();
    }

    /**
     * A ship looked at ({@code compat.vs.ShipCoats}): the liquid most of its sample points are in ({@code null}: none
     * that coats), the share of them, and the ticks since its last look. The same rules as an entity's coat.
     */
    public static void shipLook(ServerLevel level, long shipId, @Nullable LiquidProperties in, double share, int elapsed) {
        ShipData data = shipData(level);
        ShipCoat c = data.coats.get(shipId);
        if (!enabled()) {
            if (c != null) {
                data.coats.remove(shipId);
                data.setDirty();
            }
            return;
        }
        if (c == null && (in == null || !in.coat().coats())) return;
        if (c != null) c.ticks -= elapsed;
        if (in != null && in.coat().coats()) {
            int max = in.coat().durationTicks();
            int gain = Math.max(1, (int) Math.round(max * share * elapsed / (double) FULL_AFTER));
            if (c == null) {
                c = new ShipCoat(in.id(), Math.min(max, gain), max);
                data.coats.put(shipId, c);
            } else if (c.liquid.equals(in.id())) {
                c.ticks = Math.min(max, c.ticks + gain + elapsed);
            } else {
                c.ticks -= Math.max(1, (int) Math.round(c.max * share * elapsed * WASH / (double) FULL_AFTER));
                if (c.ticks <= 0) {
                    c.liquid = in.id();
                    c.max = max;
                    c.ticks = Math.min(max, gain);
                }
            }
        }
        if (c.ticks <= 0) data.coats.remove(shipId);
        data.setDirty();
    }

    /**
     * Sends the level's ship coats to its players (for the drips their clients draw): when a ship gets, loses or
     * changes its coat's liquid, and every five seconds while any ship is coated (clients count the ticks down
     * themselves). Called by {@code compat.vs.ShipCoats} after each look at the level's ships.
     *
     * @since 0.1.35
     */
    public static void syncShips(ServerLevel level) {
        ShipData data = shipData(level);
        long now = level.getGameTime();
        boolean same = data.sent.size() == data.coats.size();
        if (same) {
            for (Long2ObjectMap.Entry<ShipCoat> e : data.coats.long2ObjectEntrySet()) {
                if (!e.getValue().liquid.equals(data.sent.get(e.getLongKey()))) {
                    same = false;
                    break;
                }
            }
        }
        if (same && (data.coats.isEmpty() || now - data.sentAt < 100)) return;
        data.sent.clear();
        for (Long2ObjectMap.Entry<ShipCoat> e : data.coats.long2ObjectEntrySet()) data.sent.put(e.getLongKey(), e.getValue().liquid);
        data.sentAt = now;
        CoatNet.ShipCoats message = shipMessage(data);
        for (ServerPlayer player : level.players()) CoatNet.sendShipsTo(player, message);
    }

    private static CoatNet.ShipCoats shipMessage(ShipData data) {
        int n = Math.min(data.coats.size(), CoatNet.ShipCoats.MAX);
        long[] ids = new long[n];
        String[] liquids = new String[n];
        int[] ticks = new int[n], max = new int[n];
        int i = 0;
        for (Long2ObjectMap.Entry<ShipCoat> e : data.coats.long2ObjectEntrySet()) {
            if (i >= n) break;
            ids[i] = e.getLongKey();
            liquids[i] = e.getValue().liquid.toString();
            ticks[i] = e.getValue().ticks;
            max[i] = e.getValue().max;
            i++;
        }
        return new CoatNet.ShipCoats(ids, liquids, ticks, max);
    }

    /** Forgets the coats of ships that are gone (their ids, from the caller's list of the level's ships). */
    public static void keepShips(ServerLevel level, java.util.function.LongPredicate exists) {
        ShipData data = shipData(level);
        if (data.coats.keySet().removeIf((java.util.function.LongPredicate) id -> !exists.test(id))) data.setDirty();
    }

    private static ShipData shipData(ServerLevel level) {
        return SavedDataUtil.get(level, "camafy_ship_coats", ShipData::load, ShipData::new);
    }

    private static final class ShipCoat {
        ResourceLocation liquid;
        int ticks, max;

        ShipCoat(ResourceLocation liquid, int ticks, int max) {
            this.liquid = liquid;
            this.ticks = ticks;
            this.max = max;
        }
    }

    /** Each coated ship's coat, saved with the level. */
    static final class ShipData extends SavedData {
        final Long2ObjectOpenHashMap<ShipCoat> coats = new Long2ObjectOpenHashMap<>();
        /** Not saved: each ship's coat liquid as last sent to the level's players, and when. */
        final Long2ObjectOpenHashMap<ResourceLocation> sent = new Long2ObjectOpenHashMap<>();
        long sentAt = Long.MIN_VALUE / 2;

        static ShipData load(CompoundTag tag) {
            ShipData d = new ShipData();
            ListTag list = tag.getList("ships", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag e = list.getCompound(i);
                ResourceLocation liquid = ResourceLocation.tryParse(e.getString("liquid"));
                int ticks = e.getInt("ticks");
                if (liquid != null && ticks > 0) d.coats.put(e.getLong("id"), new ShipCoat(liquid, ticks, Math.max(ticks, e.getInt("max"))));
            }
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            for (Long2ObjectMap.Entry<ShipCoat> e : coats.long2ObjectEntrySet()) {
                CompoundTag t = new CompoundTag();
                t.putLong("id", e.getLongKey());
                t.putString("liquid", e.getValue().liquid.toString());
                t.putInt("ticks", e.getValue().ticks);
                t.putInt("max", e.getValue().max);
                list.add(t);
            }
            tag.put("ships", list);
            return tag;
        }
    }
}
