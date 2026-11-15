package net.camacraft.camafy.compat.combatroll;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.minigame.MatchPolicies;
import net.camacraft.camafy.minigame.MechanicGates;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Combat Roll (the pack's dash) under a host's rules: a player can be refused the roll ({@code combatroll:roll} through
 * {@link MatchPolicies#mayUse}), and a host can set how many rolls a player has, how far one carries and how long one
 * takes to come back ({@code combatroll:count}, {@code combatroll:distance}, {@code combatroll:recharge} in seconds,
 * through {@link MatchPolicies#tuning}).
 *
 * <p>A roll is made by the player's client: it reads the roll count, distance and recharge from the player's own
 * attributes ({@code combatroll:count}, {@code combatroll:distance}, {@code combatroll:recharge}, which the game sends to
 * the client), moves the player and tells the server afterwards. So the tuning is an attribute modifier of Camafy's own
 * on each of them (transient: never saved with the player), worked out so the attribute comes to the host's value
 * exactly, and put right again whenever gear or another mod changes the attribute beneath it. Combat Roll's own
 * enchantments add their bonus on top, as they do to the plain attribute. A refusal sets the count to 0 the same way
 * (the roll bar shows none), the client is told ({@link MechanicGates}; Camafy's hook in Combat Roll's
 * {@code RollManager.isRollAvailable} answers no, so even an enchanted pair of boots rolls nothing), and a roll the
 * server hears of anyway is given no invulnerability.
 *
 * <p>Looked at twice a second for each online player while a host is registered; nothing at all without one. Switch:
 * {@code -Dcamafy.combatRollRules=false}. With Combat Roll missing, or changed so its attributes or its server event
 * are not where this was written to find them, one log line and nothing else.
 *
 * @since 0.1.95
 */
public final class CombatRolls {
    public static final ResourceLocation ROLL = new ResourceLocation("combatroll", "roll");
    public static final ResourceLocation COUNT = new ResourceLocation("combatroll", "count");
    public static final ResourceLocation DISTANCE = new ResourceLocation("combatroll", "distance");
    public static final ResourceLocation RECHARGE = new ResourceLocation("combatroll", "recharge");

    private static final boolean SWITCHED_ON = !"false".equals(System.getProperty("camafy.combatRollRules"));
    private static final int LOOK_TICKS = 10;
    /** Combat Roll's base recharge attribute: a roll's cooldown is the config's seconds times 20 over this. */
    private static final double RECHARGE_BASE = 20.0;

    private static final UUID COUNT_ID = UUID.fromString("6a3f1c52-95e1-4d6c-9f0e-2c0f6b6a1a01");
    private static final UUID DISTANCE_ID = UUID.fromString("6a3f1c52-95e1-4d6c-9f0e-2c0f6b6a1a02");
    private static final UUID RECHARGE_ID = UUID.fromString("6a3f1c52-95e1-4d6c-9f0e-2c0f6b6a1a03");
    private static final String MODIFIER_NAME = "Camafy match rules";

    private static boolean on;
    private static Attribute countAttribute, distanceAttribute, rechargeAttribute;
    private static Field config, rollCooldown;
    private static Method setInvulnerableTicks;
    /** Players who carry a modifier of Camafy's on a roll attribute. */
    private static final Set<UUID> TUNED = new HashSet<>();

    private CombatRolls() {}

    /** Called once from Camafy's mod constructor. */
    public static void init(IEventBus forge) {
        if (!SWITCHED_ON || !ModPresence.isLoaded("combatroll")) return;
        MechanicGates.clientDecides(ROLL);
        forge.addListener(CombatRolls::onServerTick);
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> TUNED.remove(e.getEntity().getUUID()));
        forge.addListener((net.minecraftforge.event.server.ServerAboutToStartEvent e) -> look());
    }

    /** Whether the rules reach Combat Roll on this side (the attributes and the server event were found). */
    public static boolean on() {
        return on;
    }

    /** Whether the client of this Camafy is refused the roll: asked by Camafy's hook in Combat Roll's {@code RollManager}. */
    public static boolean refusedHere() {
        return SWITCHED_ON && MechanicGates.refusedHere(ROLL);
    }

    private static void look() {
        if (on) return;
        try {
            countAttribute = attribute("count");
            distanceAttribute = attribute("distance");
            rechargeAttribute = attribute("recharge");
            Class<?> mod = Class.forName("net.combatroll.CombatRoll");
            config = mod.getField("config");
            rollCooldown = Class.forName("net.combatroll.config.ServerConfig").getField("roll_cooldown");
            setInvulnerableTicks = Class.forName("net.combatroll.api.RollInvulnerable").getMethod("setRollInvulnerableTicks", int.class);
            Class<?> listener = Class.forName("net.combatroll.api.event.ServerSideRollEvents$PlayerStartRolling");
            Object event = Class.forName("net.combatroll.api.event.ServerSideRollEvents").getField("PLAYER_START_ROLLING").get(null);
            Object handler = Proxy.newProxyInstance(CombatRolls.class.getClassLoader(), new Class<?>[] {listener}, (proxy, method, args) -> {
                if (method.getName().equals("onPlayerStartedRolling") && args != null && args.length > 0 && args[0] instanceof ServerPlayer p) rolled(p);
                if (method.getDeclaringClass() == Object.class) {
                    return switch (method.getName()) {
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        default -> "Camafy's Combat Roll rules";
                    };
                }
                return null;
            });
            Class.forName("net.combatroll.api.event.Event").getMethod("register", Object.class).invoke(event, handler);
            on = true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            on = false;
            Camafy.LOGGER.warn("[Camafy] Combat Roll is not the version its match rules were written for ({}): rolls can't be refused or tuned by a host", e.toString());
        }
    }

    private static Attribute attribute(String name) {
        Attribute a = ForgeRegistries.ATTRIBUTES.getValue(new ResourceLocation("combatroll", name));
        if (a == null) throw new IllegalStateException("no attribute combatroll:" + name);
        return a;
    }

    /** A roll the server heard of: none of its invulnerability for a player who is refused the roll. */
    private static void rolled(ServerPlayer player) {
        if (!MatchPolicies.mayUse(player, ROLL)) {
            try {
                setInvulnerableTicks.invoke(player, 0);
            } catch (ReflectiveOperationException | RuntimeException e) {
                // the roll keeps its invulnerability; the client was refused it anyway
            }
        }
    }

    private static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !on) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.getTickCount() % LOOK_TICKS != 0) return;
        if (TUNED.isEmpty() && !MatchPolicies.any()) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            boolean refused = !MatchPolicies.mayUse(player, ROLL);
            double count = refused ? 0 : MatchPolicies.tuning(player, COUNT);
            double distance = MatchPolicies.tuning(player, DISTANCE);
            double recharge = rechargeAttribute(MatchPolicies.tuning(player, RECHARGE));
            boolean any = hold(player, countAttribute, COUNT_ID, Double.isNaN(count) ? Double.NaN : Math.max(0, Math.floor(count)));
            any |= hold(player, distanceAttribute, DISTANCE_ID, distance);
            any |= hold(player, rechargeAttribute, RECHARGE_ID, recharge);
            if (any) TUNED.add(player.getUUID());
            else TUNED.remove(player.getUUID());
        }
    }

    /** Seconds a roll takes to come back, as Combat Roll's recharge attribute (20 is its config's own cooldown); NaN for none. */
    private static double rechargeAttribute(double seconds) {
        if (!(seconds > 0)) return Double.NaN;
        double configured = 4.0;
        try {
            Object c = config.get(null);
            if (c != null) configured = rollCooldown.getFloat(c);
        } catch (ReflectiveOperationException | RuntimeException e) {
            // Combat Roll's default cooldown
        }
        return RECHARGE_BASE * configured / seconds;
    }

    /**
     * Holds an attribute at {@code target} with a modifier of Camafy's, or takes Camafy's modifier off for NaN. True while
     * the player carries Camafy's modifier on it.
     */
    private static boolean hold(Player player, Attribute attribute, UUID id, double target) {
        AttributeInstance instance = player.getAttribute(attribute);
        if (instance == null) return false;
        AttributeModifier mine = instance.getModifier(id);
        if (!Double.isFinite(target)) {
            if (mine != null) instance.removeModifier(id);
            return false;
        }
        if (mine != null && Math.abs(instance.getValue() - attribute.sanitizeValue(target)) < 1.0E-6) return true;
        if (mine != null) instance.removeModifier(id);
        double without = instance.getValue();
        AttributeModifier modifier = Math.abs(without) > 1.0E-6
                ? new AttributeModifier(id, MODIFIER_NAME, target / without - 1.0, AttributeModifier.Operation.MULTIPLY_TOTAL)
                : new AttributeModifier(id, MODIFIER_NAME, target - without, AttributeModifier.Operation.ADDITION);
        instance.addTransientModifier(modifier);
        return true;
    }

    /** A player's roll attribute as it stands (for tests and for a look from outside); NaN without Combat Roll. */
    public static double value(Player player, ResourceLocation attribute) {
        if (!on) return Double.NaN;
        Attribute a = attribute.equals(COUNT) ? countAttribute : attribute.equals(DISTANCE) ? distanceAttribute : attribute.equals(RECHARGE) ? rechargeAttribute : null;
        AttributeInstance instance = a == null ? null : player.getAttribute(a);
        return instance == null ? Double.NaN : instance.getValue();
    }
}
