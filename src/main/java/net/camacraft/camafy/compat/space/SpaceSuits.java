package net.camacraft.camafy.compat.space;

import com.mojang.logging.LogUtils;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Space suits, for every mod: what a body wears against vacuum, cold and a star's heat, and what it breathes from where
 * the air is thin or missing or under water. A suit is armour in {@code #camafy:space_suits} (Ad Astra's space,
 * netherite space and jet suits, VS Genesis' space set; a pack adds its own there); a body is sealed when all four
 * pieces are suit pieces. Full Stop's vacuum freezing stands down for a sealed body; Camafy's star heat counts each
 * piece.
 *
 * <p><b>Air (0.1.158).</b> A sealed suit is a supply of air, by Ad Astra's own rule: a suit whose chest piece has an
 * oxygen tank (Ad Astra's {@code SpaceSuitItem}: the space, netherite space and jet suits) gives air while the tank
 * holds oxygen, and one without a tank (VS Genesis' set) always does. {@link #suppliesAir} is the one answer every
 * mod asks before it takes a body's air away: Full Stop's thin air, its vacuum suffocation and its deep-water drain,
 * and the game's own drowning (patch {@code space_suit_air}, {@code SuitBreathing}). A body breathing from its suit
 * draws on the tank at Ad Astra's own rate, one millibucket every 12 ticks ({@link #breathe}); where Ad Astra already
 * draws (its airless places, under water) nothing more is taken.
 *
 * @since 0.1.50
 */
public final class SpaceSuits {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final TagKey<Item> SPACE_SUITS = TagKey.create(Registries.ITEM, Camafy.id("space_suits"));
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    /** Ad Astra's suit tick draws one millibucket every this many ticks of the wearer's own clock. */
    public static final int DRAW_PERIOD = 12;

    private SpaceSuits() {
    }

    /** How many suit pieces {@code body} wears (0 to 4). */
    public static int pieces(LivingEntity body) {
        int n = 0;
        for (EquipmentSlot slot : ARMOR) if (body.getItemBySlot(slot).is(SPACE_SUITS)) n++;
        return n;
    }

    /** Whether {@code body} wears a whole suit: sealed against vacuum and cold. */
    public static boolean sealed(LivingEntity body) {
        return pieces(body) == ARMOR.length;
    }

    /**
     * Whether {@code body} breathes from its suit: sealed, and its chest piece's tank (Ad Astra's) holds oxygen, or the
     * suit has no tank. Either side: the tank is read from the chest piece's own data. Creative and spectator players
     * need no air and are not asked about here.
     *
     * @since 0.1.158
     */
    public static boolean suppliesAir(LivingEntity body) {
        if (!sealed(body)) return false;
        Boolean tank = Tanks.hasOxygen(body);
        return tank == null || tank;
    }

    /**
     * Whether {@code body}'s suit has an oxygen tank (an Ad Astra suit's chest piece), whatever it holds.
     *
     * @since 0.1.158
     */
    public static boolean hasTank(LivingEntity body) {
        return Tanks.isTankSuit(body.getItemBySlot(EquipmentSlot.CHEST));
    }

    /**
     * The oxygen in {@code body}'s suit tank in millibuckets, or -1 where its chest piece has no tank.
     *
     * @since 0.1.158
     */
    public static long tankMillibuckets(LivingEntity body) {
        return Tanks.millibuckets(body);
    }

    /**
     * {@code body} breathes from its suit this tick (call every tick while the suit is what keeps it breathing: thin
     * air, a vacuum, a liquid it would drown in). On the server, every {@link #DRAW_PERIOD} ticks one millibucket is
     * drawn from an Ad Astra tank, unless Ad Astra itself draws this tick (its suit draws where it finds no oxygen and
     * when the wearer's eyes are in water), so a suit empties at one rate whatever the reason. Nothing for a suit
     * without a tank, a creative or spectator player, or on the client.
     *
     * @since 0.1.158
     */
    public static void breathe(LivingEntity body) {
        if (body.level().isClientSide || body.tickCount % DRAW_PERIOD != 0) return;
        if (body instanceof Player p && (p.isCreative() || p.isSpectator())) return;
        ItemStack chest = body.getItemBySlot(EquipmentSlot.CHEST);
        if (!Tanks.isTankSuit(chest)) return;
        if (body.isEyeInFluid(FluidTags.WATER)) return; // Ad Astra draws under water
        Boolean oxygenHere = Tanks.adAstraOxygen(body);
        if (oxygenHere == null || !oxygenHere) return; // Ad Astra draws where it finds no oxygen (or can't be asked)
        Tanks.draw(chest, 1L);
    }

    /** Ad Astra's suit tanks and oxygen answer, by name (nothing of Ad Astra is needed to build or run). */
    private static final class Tanks {
        private static volatile boolean looked;
        @Nullable private static volatile Class<?> suitClass;
        @Nullable private static MethodHandle hasOxygen;      // static SpaceSuitItem.hasOxygen(Entity)
        @Nullable private static MethodHandle oxygenAmount;   // static SpaceSuitItem.getOxygenAmount(Entity), droplets
        @Nullable private static MethodHandle consume;        // SpaceSuitItem.consumeOxygen(ItemStack, long millibuckets)
        @Nullable private static MethodHandle toMillibuckets;   // FluidConstants.toMillibuckets(long)
        @Nullable private static Object oxygenApi;
        @Nullable private static MethodHandle entityOxygen;   // OxygenApi.hasOxygen(Entity)

        /** Ad Astra's suit class once its handles are found, else null (looked up once, on first use). */
        @Nullable
        private static Class<?> suit() {
            if (!looked) look();
            return suitClass;
        }

        private static boolean ready() {
            return suit() != null;
        }

        private static synchronized void look() {
            if (looked) return;
            try {
                if (!ModPresence.isLoaded("ad_astra")) return;
                try {
                    MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                    Class<?> suit = Class.forName("earth.terrarium.adastra.common.items.armor.SpaceSuitItem");
                    hasOxygen = lookup.findStatic(suit, "hasOxygen", MethodType.methodType(boolean.class, Entity.class));
                    oxygenAmount = lookup.findStatic(suit, "getOxygenAmount", MethodType.methodType(long.class, Entity.class));
                    consume = lookup.findVirtual(suit, "consumeOxygen", MethodType.methodType(void.class, ItemStack.class, long.class));
                    Class<?> constants = Class.forName("earth.terrarium.botarium.common.fluid.FluidConstants");
                    toMillibuckets = lookup.findStatic(constants, "toMillibuckets", MethodType.methodType(long.class, long.class));
                    Class<?> api = Class.forName("earth.terrarium.adastra.api.systems.OxygenApi");
                    oxygenApi = api.getField("API").get(null);
                    entityOxygen = lookup.findVirtual(api, "hasOxygen", MethodType.methodType(boolean.class, Entity.class));
                    suitClass = suit;
                } catch (Throwable t) {
                    LOGGER.warn("[Camafy] Ad Astra's suit tanks not found; every whole space suit gives air without a tank ({})", t.toString());
                    suitClass = null;
                }
            } finally {
                looked = true;
            }
        }

        static boolean isTankSuit(ItemStack chest) {
            if (chest.isEmpty()) return false;
            Class<?> suit = suit();
            return suit != null && suit.isInstance(chest.getItem());
        }

        /** Whether the tank holds oxygen; null where the chest piece has no tank. */
        @Nullable
        static Boolean hasOxygen(LivingEntity body) {
            if (!isTankSuit(body.getItemBySlot(EquipmentSlot.CHEST))) return null;
            try {
                return (boolean) hasOxygen.invoke((Entity) body);
            } catch (Throwable t) {
                disable(t);
                return null;
            }
        }

        static long millibuckets(LivingEntity body) {
            if (!isTankSuit(body.getItemBySlot(EquipmentSlot.CHEST))) return -1;
            try {
                long amount = (long) oxygenAmount.invoke((Entity) body);
                return (long) toMillibuckets.invoke(amount);
            } catch (Throwable t) {
                disable(t);
                return -1;
            }
        }

        /** Ad Astra's own answer for whether there is oxygen where {@code body} breathes; null if it can't be asked. */
        @Nullable
        static Boolean adAstraOxygen(LivingEntity body) {
            if (!ready()) return null;
            try {
                return (boolean) entityOxygen.invoke(oxygenApi, (Entity) body);
            } catch (Throwable t) {
                disable(t);
                return null;
            }
        }

        static void draw(ItemStack chest, long millibuckets) {
            try {
                consume.invoke(chest.getItem(), chest, millibuckets);
            } catch (Throwable t) {
                disable(t);
            }
        }

        private static synchronized void disable(Throwable t) {
            if (suitClass != null) LOGGER.warn("[Camafy] Ad Astra's suit tank query failed; every whole space suit gives air without a tank from now on", t);
            suitClass = null;
        }
    }
}
