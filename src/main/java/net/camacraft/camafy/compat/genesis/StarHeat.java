package net.camacraft.camafy.compat.genesis;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.compat.vs.ShipFire;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.liquid.Melting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Stars burn what comes close ({@code genesis.starHeat}): VS Genesis' stars ({@code genesis:star}) had no effect on
 * anything but the light, so a ship could park inside the sun.
 *
 * <p>Twice a second, in Genesis' space, for every star whose heat reaches anywhere ({@link CelestialSettings.Entry#heatRangeFor},
 * 2.5 of its radii from its centre by default): the heat at a distance {@code d} from the centre is
 * {@code h = (reach - d) / (reach - radius)} (0 at the reach, 1 at the surface), and inside the star (closer than its
 * radius) it is the furnace.
 * <ul>
 *   <li>A living thing takes {@code 8 h^2} (16 h^2 a second) as {@code camafy:star_heat}, inside 40 (80 a second), and is
 *   set alight. What it wears and has protects: Fire Resistance takes half (inside, a third), each level of Fire
 *   Protection 6% (at most 60%), each piece of {@code #camafy:heat_resistant_armor} (Ad Astra's netherite space suit
 *   and jet suit) 22% and of {@code #camafy:space_suits} 10%; a fire-immune mob (a blaze) 70%. Protections multiply;
 *   at least 2% of the heat gets through outside, and a quarter inside. Creative and spectator players are left alone.</li>
 *   <li>An item burns as in a fire (fire-proof ones, netherite, don't); other entities (boats, minecarts, armour stands)
 *   take the heat as living things do.</li>
 *   <li>A ship catches fire ({@link ShipFire#ignite}: flames over it, its flammable blocks alight with doFireTick), and
 *   its blocks melt where the star is hotter than their melting point ({@link net.camacraft.camafy.liquid.Melting}: Flow
 *   Fun!'s glass, gold and iron into their molten liquids), {@code 2 + 1%} of them a pass, those nearest the star first.
 *   The heat's temperature is {@value #SURFACE_K} K times {@code h^2} (the sun's photosphere at its surface: glass melts
 *   from about 1.6 radii, iron from 1.5). Inside the star the ship is consumed: its blocks nearest the star's centre
 *   melt or go, {@code 8 + 2%} of them a pass.</li>
 * </ul>
 * Distances are space blocks (bodies stand at their size in Genesis' space; things there at 1/16). Since 0.1.50.
 */
public final class StarHeat {
    public static final ResourceKey<DamageType> STAR_HEAT = ResourceKey.create(Registries.DAMAGE_TYPE, Camafy.id("star_heat"));
    public static final TagKey<Item> HEAT_RESISTANT_ARMOR = TagKey.create(Registries.ITEM, Camafy.id("heat_resistant_armor"));
    public static final TagKey<Item> SPACE_SUITS = net.camacraft.camafy.compat.space.SpaceSuits.SPACE_SUITS;
    private static final int PERIOD = 10;
    /** A star's surface temperature, kelvin (the sun's photosphere); the heat's temperature is this times h squared. */
    public static final double SURFACE_K = 5800.0;
    /** {@code -Dcamafy.debugStarHeat=true}: a log line per pass with what it found. */
    private static final boolean DEBUG = Boolean.getBoolean("camafy.debugStarHeat");
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private StarHeat() {
    }

    public static void init(IEventBus forge) {
        forge.addListener((TickEvent.LevelTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END && e.level instanceof ServerLevel level && level.getGameTime() % PERIOD == 0
                    && net.camacraft.camafy.tick.TickRates.of(level).runsNormally()) tick(level); // not while frozen (/tick)
        });
    }

    /**
     * The heat at {@code pos} in {@code level}: 0 nowhere near a star, 1 at a star's surface, above 1 inside (1 + how deep,
     * in radii). The hottest star counts.
     */
    public static double heatAt(ServerLevel level, Vec3 pos) {
        if (!Celestials.isSpace(level)) return 0;
        double best = 0;
        for (Celestials.Body star : stars(level)) best = Math.max(best, heat(star, pos.distanceTo(star.position())));
        return best;
    }

    /** The heat's temperature in kelvin at {@code h} (0 outside a star's reach). */
    public static double temperature(double h) {
        return h <= 0 ? 0 : SURFACE_K * Math.min(1.0, h) * Math.min(1.0, h) + (h > 1 ? SURFACE_K * (h - 1) : 0);
    }

    /** What fraction of a star's heat reaches {@code entity} (1: all of it), outside a star or {@code inside} one. */
    public static double exposure(Entity entity, boolean inside) {
        double through = 1;
        if (entity instanceof LivingEntity living) {
            if (living.hasEffect(MobEffects.FIRE_RESISTANCE)) through *= inside ? 2.0 / 3.0 : 0.5;
            int protection = 0, resistant = 0, suits = 0;
            for (EquipmentSlot slot : ARMOR) {
                ItemStack stack = living.getItemBySlot(slot);
                if (stack.isEmpty()) continue;
                protection += stack.getEnchantmentLevel(Enchantments.FIRE_PROTECTION);
                if (stack.is(HEAT_RESISTANT_ARMOR)) resistant++;
                else if (stack.is(SPACE_SUITS)) suits++;
            }
            through *= 1 - Math.min(0.6, protection * 0.06);
            through *= 1 - 0.22 * resistant;
            through *= 1 - 0.10 * suits;
        }
        if (entity.fireImmune()) through *= 0.3;
        return Math.max(inside ? 0.25 : 0.02, through);
    }

    private static List<Celestials.Body> stars(ServerLevel level) {
        List<Celestials.Body> out = new ArrayList<>();
        for (Celestials.Body body : Celestials.bodies(level)) {
            if (body.kind() == Celestials.Kind.STAR && body.settings().heatRangeFor(body.kind()) > 1.0) out.add(body);
        }
        return out;
    }

    /** {@code h} at {@code d} from a star's centre: 0 at its reach, 1 at its surface, 1 + depth / radius inside. */
    private static double heat(Celestials.Body star, double d) {
        double r = star.radius(), reach = r * star.settings().heatRangeFor(star.kind());
        if (d >= reach) return 0;
        if (d <= r) return 1 + (r - d) / r;
        return (reach - d) / (reach - r);
    }

    private static void tick(ServerLevel level) {
        if (!CamafyConfig.genesisStarHeat() || !Celestials.isSpace(level)) return;
        List<Celestials.Body> stars = stars(level);
        if (stars.isEmpty()) return;
        DamageSource source = null;
        int seen = 0, burned = 0;
        for (Celestials.Body star : stars) {
            Vec3 c = star.position();
            double reach = star.radius() * star.settings().heatRangeFor(star.kind());
            double reach2 = reach * reach;
            // every loaded entity, by distance (space holds few, and a box this size is no help to the section lookup)
            List<Entity> near = new ArrayList<>();
            for (Entity entity : level.getAllEntities()) {
                if (entity != null && entity.isAlive() && !entity.isSpectator() && entity.position().distanceToSqr(c) < reach2) near.add(entity);
            }
            for (Entity entity : near) {
                seen++;
                double h = heat(star, entity.position().distanceTo(c));
                if (h <= 0.02) continue;
                if (entity instanceof Player p && (p.isCreative() || p.isSpectator())) continue;
                if (entity.getVehicle() != null && entity.getVehicle().isAlive() && !(entity instanceof LivingEntity)) continue;
                if (source == null) source = new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(STAR_HEAT));
                burn(level, entity, h, source);
                burned++;
            }
            Ships.forEachLoaded(level, ship -> {
                if (ship.isStatic()) return;
                Vec3 at = ship.position();
                if (at == null) return;
                double h = heat(star, at.distanceTo(c));
                if (h <= 0.05) return;
                ShipFire.ignite(level, ship.id(), h > 1 ? 400 : 160);
                melt(level, ship, star, h > 1);
            });
        }
        if (DEBUG) Camafy.LOGGER.info("[Camafy] star heat in {}: {} stars, {} entities in reach, {} burned", level.dimension().location(), stars.size(), seen, burned);
    }

    private static void burn(ServerLevel level, Entity entity, double h, DamageSource source) {
        boolean inside = h > 1;
        if (entity instanceof ItemEntity item) {
            item.hurt(level.damageSources().inFire(), inside ? 20F : (float) (4 * h));
            return;
        }
        double through = exposure(entity, inside);
        float damage = (float) ((inside ? 40.0 : 8.0 * h * h) * through);
        if (damage < 0.05F) return;
        if (through > 0.3) entity.setSecondsOnFire((int) Math.ceil(2 + 6 * Math.min(1, h)));
        entity.hurt(source, damage);
    }

    /**
     * A ship's blocks nearest the star melt where it is hotter than their melting point; {@code inside} the star every
     * block nearest its centre melts or goes.
     */
    private static void melt(ServerLevel level, ShipRef ship, Celestials.Body star, boolean inside) {
        record Cell(BlockPos pos, double distance) {
        }
        Vec3 c = star.position();
        List<Cell> cells = new ArrayList<>();
        int[] total = {0};
        ship.forEachBlock(state -> !state.isAir(), (pos, state) -> {
            total[0]++;
            if (!inside && Melting.meltOf(state) == null) return;
            Vec3 world = ship.toWorld(Vec3.atCenterOf(pos));
            if (world != null) cells.add(new Cell(pos.immutable(), world.distanceTo(c)));
        });
        if (cells.isEmpty()) return;
        cells.sort(Comparator.comparingDouble(Cell::distance));
        int n = Math.min(cells.size(), inside ? 8 + total[0] / 50 : 2 + total[0] / 100);
        int done = 0;
        for (int i = 0; i < cells.size() && done < n; i++) {
            BlockPos pos = cells.get(i).pos();
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) continue;
            BlockState molten = Melting.meltAt(state, temperature(heat(star, cells.get(i).distance())));
            if (molten == null && !inside) continue;
            level.levelEvent(2001, pos, net.minecraft.world.level.block.Block.getId(state));
            level.setBlock(pos, molten == null ? Blocks.AIR.defaultBlockState() : molten, 3);
            done++;
        }
    }
}
