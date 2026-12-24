package net.camacraft.camafy.protection;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.combat.Combat;
import net.camacraft.camafy.compat.vs.ShipEntities;
import net.camacraft.camafy.minigame.MatchPolicies;
import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Login protection (patch {@code login_protection}, 0.1.129): a player who has just logged in (a hop between a
 * network's servers is a login on the next server) or changed dimension is out of harm's way until they are in control
 * of their game. Vanilla's 60 ticks of spawn invulnerability are counted on the server whatever the client does, and
 * a login in this pack spends 10 to 50 s on JEI's start and the terrain, a hop a few seconds to a JEI rebuild of 25 s.
 *
 * <p><b>While protected:</b> no damage except what is in {@code #minecraft:bypasses_invulnerability} ({@code /kill},
 * the void); mobs neither take the player as their target nor keep them (the targets held when it starts are dropped,
 * and a mob that still holds them lets go as it ticks); no knockback, explosions' included; other players' attacks do
 * nothing.
 *
 * <p><b>It ends</b>, for a {@link Cause} that waits for control ({@link Cause#LOGIN}, {@link Cause#DIMENSION_CHANGE}),
 * at whichever comes first: (a) the player acts on the server (attacks, uses an item or a block, breaks or places, opens
 * a container, drops an item); (b) their game reports the first movement, jump, sneak, attack or use key once every
 * loading screen is gone ({@link ProtectionNet.Input}); the server also ends it when it sees them walk more than
 * {@code moveBlocks} from where it began, jump, sneak or sprint; (c) their game has reported the world drawn
 * ({@link ProtectionNet.Ready}, once a second) for {@code idleGraceSeconds}: a game frozen by a JEI rebuild sends
 * nothing and so is not counted as idle; (d) {@code maxSeconds} after it began, whatever the game says. A client's
 * reports can only end it sooner. Also when the player dies, logs out or is put in combat, and through {@link #end}.
 * A fall the player is in as it ends (logged out in the air, or on something that is gone) stays harmless until they
 * land, unless it ended by an attack or in combat (0.1.167).
 *
 * <p><b>Not protected:</b> a player who logs in in combat ({@link Combat#isTagged}, a tag kept while their body
 * waited) or dead (their body was killed while they were away, which {@code CombatBodies} carries out first; saved
 * dead), creative and spectator players, fake players, a respawn (the game's and the games' own rules), and a player
 * a match host keeps to its own protection ({@link MatchPolicies#loginProtection}).
 *
 * <p>Server thread only. {@code [loginProtection]} in {@code camafy-common.toml}; {@code /camafy protection}.
 *
 * @since 0.1.129
 */
public final class LoginProtection {
    public static final String PATCH = "login_protection";
    private static final String NODE = "command.camafy.protection";
    private static final int NODE_LEVEL = 2;
    /** Reports from a client closer together than this count once. */
    private static final long READY_SPACING_NS = 700_000_000L;
    /** A step across the ground longer than this in one tick is a teleport, not a walk. */
    private static final double TELEPORT_STEP = 1.5;
    /** How far round a protected player mobs lose them as their target. */
    private static final double TARGET_RANGE = 64.0;

    /** How a protection may end besides its time running out. */
    public enum Ending {
        /** The player attacks something. */
        ATTACK,
        /** The player uses an item or a block, breaks or places, opens a container or drops an item. */
        ACT,
        /** The player is in control: a key their game reports, a walk the server sees, idle with the world drawn. */
        CONTROL
    }

    /** Why a protection ended. */
    public enum Reason {
        ATTACKED, ACTED, INPUT, MOVED, IDLE, TIMED_OUT, IN_COMBAT, DIED, LEFT, ENDED, REPLACED;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** What started a protection, and which of the {@link Ending}s end it. */
    public record Cause(ResourceLocation id, Set<Ending> endings) {
        /** A login, a hop's arrival included. */
        public static final Cause LOGIN = untilControl(Camafy.id("login"));
        /** A change of dimension ({@code onDimensionChange}). */
        public static final Cause DIMENSION_CHANGE = untilControl(Camafy.id("dimension_change"));
        /** Given by staff ({@code /camafy protection give}). */
        public static final Cause STAFF = untilControl(Camafy.id("staff"));

        public Cause {
            endings = endings.isEmpty() ? Set.of() : Collections.unmodifiableSet(EnumSet.copyOf(endings));
        }

        /** Until the player is in control, acts or attacks, as a login's. */
        public static Cause untilControl(ResourceLocation id) {
            return new Cause(id, EnumSet.allOf(Ending.class));
        }

        /** For its time, ended early only by the endings named (none: only by its time, a death or {@link #end}). */
        public static Cause timed(ResourceLocation id, Ending... endings) {
            EnumSet<Ending> set = EnumSet.noneOf(Ending.class);
            Collections.addAll(set, endings);
            return new Cause(id, set);
        }

        public boolean endsOn(Ending ending) {
            return endings.contains(ending);
        }
    }

    /** A player's protection as it stands: its cause, how long it has run and may run, and what their game reported. */
    public record Protection(Cause cause, long elapsedMillis, long maxMillis, boolean clientReady, int readyReports, long readyMillis) {}

    private static final class State {
        final int id;
        final Cause cause;
        final long startNs;
        final long maxNs;
        ResourceKey<Level> dimension;
        double anchorX, anchorZ, lastX, lastZ;
        boolean anchored;
        int readyReports;
        long lastReadyNs;
        long readyNs = -1;
        long lineNs = -1;

        State(int id, Cause cause, long startNs, long maxNs) {
            this.id = id;
            this.cause = cause;
            this.startNs = startNs;
            this.maxNs = maxNs;
        }

        long elapsedMs(long now) {
            return (now - startNs) / 1_000_000L;
        }

        /** When the game first reported the world drawn, in ms after the start, or -1. */
        long readyMs() {
            return readyNs < 0 ? -1 : (readyNs - startNs) / 1_000_000L;
        }
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    /** Players still in a fall that began while they were protected: when it stops counting whatever happens (ns). */
    private static final Map<UUID, Fall> FALLS = new HashMap<>();
    private static final long LONGEST_FALL_NS = 20_000_000_000L;
    /** The landing is judged on the tick of the ground or one or two after it. */
    private static final int LANDING_TICKS = 3;

    private static final class Fall {
        final long until = System.nanoTime() + LONGEST_FALL_NS;
        int landed;
    }
    private static int nextId = 1;
    private static int ticks;
    private static boolean registered;
    private static int started, endedCount;

    private LoginProtection() {}

    /** Whether the patch is on in this run. */
    public static boolean enabled() {
        return Patches.isOn(PATCH);
    }

    /** Called once from Camafy's mod constructor: the channel always (clients answer any server), the rest with the patch. */
    public static synchronized void init(IEventBus forge) {
        ProtectionNet.init();
        if (registered || !enabled()) return;
        registered = true;
        Permissions.entry(Camafy.MODID, NODE, NODE_LEVEL);
        // after combat logging's own login handler: a returning player whose body was killed is dead by then, and a
        // body that lasted has given its tag back
        forge.addListener(EventPriority.LOW, false, PlayerEvent.PlayerLoggedInEvent.class, e -> {
            if (e.getEntity() instanceof ServerPlayer p) protectOnArrival(p, Cause.LOGIN);
        });
        forge.addListener(EventPriority.LOW, false, PlayerEvent.PlayerChangedDimensionEvent.class, e -> {
            if (e.getEntity() instanceof ServerPlayer p && LoginProtectionConfig.onDimensionChange()) protectOnArrival(p, Cause.DIMENSION_CHANGE);
        });
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) finish(p, Reason.LEFT, "logged out", false);
        });
        forge.addListener((PlayerEvent.PlayerRespawnEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) finish(p, Reason.DIED, "respawned", true);
        });
        forge.addListener(EventPriority.LOWEST, false, LivingDeathEvent.class, e -> {
            if (e.getEntity() instanceof ServerPlayer p) finish(p, Reason.DIED, "died", true);
        });
        forge.addListener(EventPriority.HIGHEST, false, LivingAttackEvent.class, LoginProtection::onAttack);
        forge.addListener(EventPriority.HIGHEST, false, AttackEntityEvent.class, LoginProtection::onAttackEntity);
        forge.addListener(EventPriority.HIGHEST, false, LivingChangeTargetEvent.class, e -> {
            if (e.getNewTarget() instanceof ServerPlayer p && STATES.containsKey(p.getUUID())) e.setCanceled(true);
        });
        // a mob that holds a protected player as its target by any other way (set before the protection began while its
        // chunk wasn't ticking yet, a mod writing the field) lets go before it acts on it: asked as each mob ticks
        forge.addListener((LivingEvent.LivingTickEvent e) -> {
            if (!STATES.isEmpty() && e.getEntity() instanceof Mob m && !m.level().isClientSide()) letGo(m);
        });
        forge.addListener(EventPriority.HIGHEST, false, LivingKnockBackEvent.class, e -> {
            if (e.getEntity() instanceof ServerPlayer p && STATES.containsKey(p.getUUID())) e.setCanceled(true);
        });
        forge.addListener(EventPriority.LOW, false, ExplosionEvent.Detonate.class, e -> {
            if (!STATES.isEmpty()) e.getAffectedEntities().removeIf(en -> en instanceof ServerPlayer p && STATES.containsKey(p.getUUID()));
        });
        forge.addListener((PlayerInteractEvent.RightClickBlock e) -> acted(e.getEntity(), "used a block"));
        forge.addListener((PlayerInteractEvent.RightClickItem e) -> acted(e.getEntity(), "used an item"));
        forge.addListener((PlayerInteractEvent.EntityInteract e) -> acted(e.getEntity(), "used an entity"));
        forge.addListener((PlayerInteractEvent.EntityInteractSpecific e) -> acted(e.getEntity(), "used an entity"));
        forge.addListener((PlayerInteractEvent.LeftClickBlock e) -> acted(e.getEntity(), "hit a block"));
        forge.addListener((BlockEvent.BreakEvent e) -> acted(e.getPlayer(), "broke a block"));
        forge.addListener((BlockEvent.EntityPlaceEvent e) -> acted(e.getEntity(), "placed a block"));
        forge.addListener((PlayerContainerEvent.Open e) -> acted(e.getEntity(), "opened a container"));
        forge.addListener((ItemTossEvent e) -> acted(e.getPlayer(), "dropped an item"));
        forge.addListener((LivingEvent.LivingJumpEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) moved(p, "jumped");
        });
        forge.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END) tick(e.getServer());
        });
        forge.addListener((ServerStoppedEvent e) -> {
            STATES.clear();
            FALLS.clear();
        });
        forge.addListener(LoginProtection::registerCommands);
    }

    // ---- the API ---------------------------------------------------------------------------------------------

    /** Whether {@code player} is protected now. */
    public static boolean isProtected(ServerPlayer player) {
        return player != null && STATES.containsKey(player.getUUID());
    }

    /** {@code player}'s protection as it stands, if they have one. */
    public static Optional<Protection> of(ServerPlayer player) {
        State s = player == null ? null : STATES.get(player.getUUID());
        if (s == null) return Optional.empty();
        long now = System.nanoTime();
        return Optional.of(new Protection(s.cause, s.elapsedMs(now), s.maxNs / 1_000_000L, s.readyNs >= 0, s.readyReports, s.readyMs()));
    }

    /**
     * Protects {@code player} for at most {@code maxTicks} (of 50 ms, counted by the clock), ended early as
     * {@code cause} says. A protection they already have is replaced. False when it didn't begin: the patch is off,
     * the player is dead, a creative or spectator player, in combat, or a listener of {@link LoginProtectionEvent.Start}
     * cancelled it.
     */
    public static boolean protect(ServerPlayer player, Cause cause, int maxTicks) {
        if (!enabled() || player == null || cause == null || maxTicks <= 0 || !eligible(player)) return false;
        if (MinecraftForge.EVENT_BUS.post(new LoginProtectionEvent.Start(player, cause, maxTicks))) return false;
        State old = STATES.get(player.getUUID());
        if (old != null) finish(player, Reason.REPLACED, "replaced by " + cause.id(), true);
        long now = System.nanoTime();
        State s = new State(nextId++, cause, now, maxTicks * 50_000_000L);
        if (nextId > 1_000_000_000) nextId = 1;
        s.dimension = player.level().dimension();
        STATES.put(player.getUUID(), s);
        started++;
        dropTargets(player);
        if (cause.endsOn(Ending.CONTROL) && ProtectionNet.NET.hasChannel(player)) ProtectionNet.NET.toPlayer(player, new ProtectionNet.Start(s.id));
        Camafy.LOGGER.debug("Camafy: {} is protected ({}), up to {} s", player.getGameProfile().getName(), cause.id(), maxTicks / 20);
        return true;
    }

    /** Ends {@code player}'s protection now ({@code why} goes to the log and the end event). False when they had none. */
    public static boolean end(ServerPlayer player, String why) {
        if (player == null || !STATES.containsKey(player.getUUID())) return false;
        finish(player, Reason.ENDED, why == null || why.isBlank() ? "ended" : why, true);
        return true;
    }

    /** How many protections began and ended in this run (for tests and {@code /camafy protection}). */
    public static int[] counts() {
        return new int[]{started, endedCount};
    }

    // ---- starting --------------------------------------------------------------------------------------------

    private static boolean eligible(ServerPlayer p) {
        if (p instanceof FakePlayer || p.isRemoved() || !p.isAlive() || p.isDeadOrDying()) return false;
        if (p.isCreative() || p.isSpectator()) return false;
        return !Combat.isTagged(p);
    }

    private static void protectOnArrival(ServerPlayer p, Cause cause) {
        if (!eligible(p)) {
            // a player who arrives in combat or dead keeps whatever protection they had no longer
            if (STATES.containsKey(p.getUUID())) finish(p, Combat.isTagged(p) ? Reason.IN_COMBAT : Reason.DIED, "arrived unprotected", true);
            return;
        }
        if (Boolean.FALSE.equals(MatchPolicies.loginProtection(p))) return; // the host's own protection decides
        protect(p, cause, LoginProtectionConfig.maxSeconds() * 20);
    }

    /** Mobs round the player that hold them as their target let them go (and their anger at them). */
    private static void dropTargets(ServerPlayer p) {
        List<Mob> mobs = p.serverLevel().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(TARGET_RANGE), m -> true);
        for (Mob m : mobs) letGo(m);
    }

    /** A mob lets go of a protected player it holds as its target, in its brain or in its anger. */
    private static void letGo(Mob m) {
        if (m.getTarget() instanceof ServerPlayer p && STATES.containsKey(p.getUUID())) m.setTarget(null);
        Brain<?> brain = m.getBrain();
        if (brain.hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                && brain.getMemory(MemoryModuleType.ATTACK_TARGET).orElse(null) instanceof ServerPlayer p && STATES.containsKey(p.getUUID())) {
            brain.eraseMemory(MemoryModuleType.ATTACK_TARGET);
        }
        if (brain.hasMemoryValue(MemoryModuleType.ANGRY_AT)) {
            UUID angry = brain.getMemory(MemoryModuleType.ANGRY_AT).orElse(null);
            if (angry != null && STATES.containsKey(angry)) brain.eraseMemory(MemoryModuleType.ANGRY_AT);
        }
        if (m instanceof NeutralMob n && n.getPersistentAngerTarget() != null && STATES.containsKey(n.getPersistentAngerTarget())) n.stopBeingAngry();
    }

    // ---- what the client reports ------------------------------------------------------------------------------

    static void onReady(ServerPlayer p, int id) {
        State s = STATES.get(p.getUUID());
        if (s == null || s.id != id || !s.cause.endsOn(Ending.CONTROL)) return;
        long now = System.nanoTime();
        if (s.lastReadyNs != 0 && now - s.lastReadyNs < READY_SPACING_NS) return; // a burst counts once
        s.lastReadyNs = now;
        if (s.readyNs < 0) s.readyNs = now;
        s.readyReports++;
        // the first report says the world is drawn; each one after it is a second of standing idle in it, and the grace
        // is as many reports and as many seconds by the clock (a game catching up on its ticks reports a little faster)
        int grace = LoginProtectionConfig.idleGraceSeconds();
        if (s.readyReports - 1 >= grace && now - s.readyNs >= grace * 1_000_000_000L) {
            finish(p, Reason.IDLE, "idle for " + (s.readyReports - 1) + " reports with the world drawn", true);
        }
    }

    static void onInput(ServerPlayer p, int id) {
        State s = STATES.get(p.getUUID());
        if (s == null || s.id != id || !s.cause.endsOn(Ending.CONTROL)) return;
        finish(p, Reason.INPUT, "pressed a key", true);
    }

    // ---- what the server sees ---------------------------------------------------------------------------------

    private static void onAttack(LivingAttackEvent e) {
        if (e.getEntity().level().isClientSide()) return;
        DamageSource source = e.getSource();
        if (!FALLS.isEmpty() && FALLS.containsKey(e.getEntity().getUUID()) && source.is(DamageTypeTags.IS_FALL)
                && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            e.setCanceled(true);
            return;
        }
        if (STATES.isEmpty()) return;
        // whoever fights gives their protection up (their own arrow or spell counts; their pet's bite does not)
        if (source.getEntity() instanceof ServerPlayer attacker && attacker != e.getEntity()) attacked(attacker);
        if (e.getEntity() instanceof ServerPlayer victim && STATES.containsKey(victim.getUUID())
                && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            e.setCanceled(true);
        }
    }

    private static void onAttackEntity(AttackEntityEvent e) {
        if (STATES.isEmpty() || !(e.getEntity() instanceof ServerPlayer attacker)) return;
        attacked(attacker);
        // another player's swing at a protected one does nothing at all (no hit, no knockback, no sweep)
        if (e.getTarget() instanceof ServerPlayer victim && victim != attacker && STATES.containsKey(victim.getUUID())) e.setCanceled(true);
    }

    private static void attacked(ServerPlayer p) {
        State s = STATES.get(p.getUUID());
        if (s != null && s.cause.endsOn(Ending.ATTACK)) finish(p, Reason.ATTACKED, "attacked", true);
    }

    private static void acted(@Nullable Entity who, String what) {
        if (STATES.isEmpty() || !(who instanceof ServerPlayer p)) return;
        State s = STATES.get(p.getUUID());
        if (s != null && s.cause.endsOn(Ending.ACT)) finish(p, Reason.ACTED, what, true);
    }

    private static void moved(ServerPlayer p, String what) {
        if (STATES.isEmpty()) return;
        State s = STATES.get(p.getUUID());
        if (s != null && s.cause.endsOn(Ending.CONTROL)) finish(p, Reason.MOVED, what, true);
    }

    /** The falls that began under a protection: over once the player has landed, flies or has something under them. */
    private static void falls(MinecraftServer server) {
        if (FALLS.isEmpty()) return;
        long now = System.nanoTime();
        FALLS.entrySet().removeIf(e -> {
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            Fall f = e.getValue();
            if (p == null || !p.isAlive() || now - f.until > 0 || p.isFallFlying() || p.getAbilities().flying || p.isPassenger()) return true;
            return (p.onGround() || p.isInWater() || p.onClimbable()) && ++f.landed > LANDING_TICKS;
        });
    }

    private static void tick(MinecraftServer server) {
        falls(server);
        if (STATES.isEmpty()) return;
        ticks++;
        long now = System.nanoTime();
        for (Map.Entry<UUID, State> entry : new ArrayList<>(STATES.entrySet())) {
            State s = entry.getValue();
            ServerPlayer p = server.getPlayerList().getPlayer(entry.getKey());
            if (p == null) {
                STATES.remove(entry.getKey());
                continue;
            }
            if (now - s.startNs >= s.maxNs) {
                finish(p, Reason.TIMED_OUT, "after " + s.maxNs / 1_000_000_000L + " s", true);
                continue;
            }
            if (!p.isAlive() || p.isDeadOrDying()) {
                finish(p, Reason.DIED, "died", true);
                continue;
            }
            if (Combat.isTagged(p)) {
                finish(p, Reason.IN_COMBAT, "in combat", true);
                continue;
            }
            if (s.cause.endsOn(Ending.CONTROL) && walked(p, s)) continue;
            if (s.cause.endsOn(Ending.CONTROL) && LoginProtectionConfig.showMessage()) line(p, s, now);
        }
    }

    /** The walk, sneak or sprint the server sees; true when it ended the protection. */
    private static boolean walked(ServerPlayer p, State s) {
        if (p.isShiftKeyDown() || p.isSprinting()) {
            finish(p, Reason.MOVED, p.isShiftKeyDown() ? "sneaked" : "sprinted", true);
            return true;
        }
        Vec3 at = p.position();
        double stepX = at.x - s.lastX, stepZ = at.z - s.lastZ;
        boolean carried = p.isPassenger() && p.getVehicle() != null && p.getVehicle().getControllingPassenger() != p;
        boolean teleported = stepX * stepX + stepZ * stepZ > TELEPORT_STEP * TELEPORT_STEP;
        s.lastX = at.x;
        s.lastZ = at.z;
        if (!s.anchored || carried || teleported || s.dimension != p.level().dimension() || ShipEntities.ticksSinceShip(p) <= 2) {
            // a vehicle they don't steer, a ship's deck, a teleport: where they are now is where it begins
            s.anchored = true;
            s.anchorX = at.x;
            s.anchorZ = at.z;
            s.dimension = p.level().dimension();
            return false;
        }
        double dx = at.x - s.anchorX, dz = at.z - s.anchorZ;
        double limit = LoginProtectionConfig.moveBlocks();
        if (dx * dx + dz * dz > limit * limit) {
            finish(p, Reason.MOVED, "walked " + String.format(Locale.ROOT, "%.1f", Math.sqrt(dx * dx + dz * dz)) + " blocks", true);
            return true;
        }
        return false;
    }

    private static Component message() {
        return Component.translatableWithFallback("camafy.protection.bar", "Protected until you move").withStyle(ChatFormatting.AQUA);
    }

    /**
     * The line above the hotbar, every two seconds once the game has drawn the world (or after ten seconds without a word from it).
     * Not where a match host says no combat tags hold for the player (0.1.143: Game Start's hub and its games with {@code combat_tags}
     * off; there is nothing to be protected from that the player could tell), unless {@code showMessageWithoutCombatTags}.
     */
    private static void line(ServerPlayer p, State s, long now) {
        boolean visible = s.readyNs >= 0 || now - s.startNs > 10_000_000_000L;
        if (!visible || (s.lineNs >= 0 && now - s.lineNs < 2_000_000_000L)) return;
        s.lineNs = now;
        if (!LoginProtectionConfig.showMessageWithoutCombatTags() && !MatchPolicies.combatTags(p)) return;
        p.displayClientMessage(message(), true);
    }

    /** Ends a protection: the player's game told, the line taken away, the event posted, one log line. */
    private static void finish(ServerPlayer p, Reason reason, String detail, boolean online) {
        State s = STATES.remove(p.getUUID());
        if (s == null) return;
        endedCount++;
        long now = System.nanoTime();
        boolean own = reason != Reason.ATTACKED && reason != Reason.IN_COMBAT && reason != Reason.DIED && reason != Reason.LEFT && reason != Reason.REPLACED;
        if (online && own && s.cause.endsOn(Ending.CONTROL) && !p.onGround() && p.fallDistance > 1.0F && !p.isFallFlying() && !p.getAbilities().flying) {
            FALLS.put(p.getUUID(), new Fall());
        }
        if (online && s.cause.endsOn(Ending.CONTROL) && ProtectionNet.NET.hasChannel(p)) ProtectionNet.NET.toPlayer(p, new ProtectionNet.End(s.id));
        // the line says "protected" for three seconds after it was sent: take it away when it would still show
        if (online && s.lineNs >= 0 && now - s.lineNs < 3_500_000_000L) p.displayClientMessage(Component.empty(), true);
        long ms = s.elapsedMs(now);
        MinecraftForge.EVENT_BUS.post(new LoginProtectionEvent.End(p, s.cause, reason, detail, ms, s.readyMs()));
        String ready = s.readyNs < 0 ? "never reported the world drawn" : "world drawn after " + secs((s.readyNs - s.startNs) / 1_000_000L) + " s";
        Camafy.LOGGER.info("Camafy: {}'s protection ({}) ended after {} s: {} ({}; {})", p.getGameProfile().getName(), s.cause.id(),
                secs(ms), reason.id(), detail, ready);
    }

    private static String secs(long ms) {
        return String.format(Locale.ROOT, "%.1f", ms / 1000.0);
    }

    // ---- /camafy protection ----------------------------------------------------------------------------------

    private static void registerCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("camafy").then(Commands.literal("protection")
                .requires(Permissions.require(Camafy.MODID, NODE, NODE_LEVEL))
                .executes(LoginProtection::list)
                .then(Commands.literal("end").then(Commands.argument("player", EntityArgument.player())
                        .executes(c -> endCommand(c, EntityArgument.getPlayer(c, "player")))))
                .then(Commands.literal("give").then(Commands.argument("player", EntityArgument.player())
                        .executes(c -> give(c, EntityArgument.getPlayer(c, "player"), LoginProtectionConfig.maxSeconds()))
                        .then(Commands.argument("seconds", IntegerArgumentType.integer(1, 3600))
                                .executes(c -> give(c, EntityArgument.getPlayer(c, "player"), IntegerArgumentType.getInteger(c, "seconds"))))))));
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        MinecraftServer server = c.getSource().getServer();
        long now = System.nanoTime();
        List<String> lines = new ArrayList<>();
        for (Map.Entry<UUID, State> e : STATES.entrySet()) {
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            State s = e.getValue();
            lines.add((p == null ? e.getKey().toString() : p.getGameProfile().getName()) + " (" + s.cause.id() + "): " + secs(s.elapsedMs(now))
                    + " of " + s.maxNs / 1_000_000_000L + " s" + (s.readyNs >= 0 ? ", world drawn, idle " + Math.max(0, s.readyReports - 1) + " s" : ""));
        }
        c.getSource().sendSuccess(() -> Component.literal("Protected now: " + (lines.isEmpty() ? "nobody" : String.join("; ", lines))
                + " (" + started + " begun, " + endedCount + " ended since the start)"), false);
        return lines.size();
    }

    private static int endCommand(CommandContext<CommandSourceStack> c, ServerPlayer p) {
        boolean had = end(p, "ended by " + c.getSource().getTextName());
        c.getSource().sendSuccess(() -> Component.literal(had ? p.getGameProfile().getName() + "'s protection ended"
                : p.getGameProfile().getName() + " wasn't protected"), true);
        return had ? 1 : 0;
    }

    private static int give(CommandContext<CommandSourceStack> c, ServerPlayer p, int seconds) {
        boolean ok = protect(p, Cause.STAFF, seconds * 20);
        if (ok) {
            c.getSource().sendSuccess(() -> Component.literal(p.getGameProfile().getName() + " is protected for up to " + seconds
                    + " s, until they are in control"), true);
        } else {
            c.getSource().sendFailure(Component.literal(p.getGameProfile().getName() + " can't be protected now (dead, creative or spectator, in combat, or refused)"));
        }
        return ok ? 1 : 0;
    }
}
