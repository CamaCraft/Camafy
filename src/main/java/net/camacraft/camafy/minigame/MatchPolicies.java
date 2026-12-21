package net.camacraft.camafy.minigame;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The registered {@link MatchPolicy}s, combined: a player is in a match if any host says so; an
 * action is allowed only if every host allows it. With no host installed everything is allowed and
 * nobody is in a match. A policy that throws is ignored (fail open) and logged once.
 */
public final class MatchPolicies {
    private static final Map<ResourceLocation, MatchPolicy> POLICIES = new ConcurrentHashMap<>();

    private MatchPolicies() {}

    /** Registers (or replaces, for the same id) a host's policy. */
    public static void register(ResourceLocation id, MatchPolicy policy) {
        POLICIES.put(id, policy);
    }

    public static void unregister(ResourceLocation id) {
        POLICIES.remove(id);
    }

    /** Whether {@code player} has top staff's {@code /adminbypass} on: their commands pass every match refusal ({@link AdminBypass}). */
    public static boolean adminBypass(ServerPlayer player) {
        return AdminBypass.active(player);
    }

    public static boolean inMatch(ServerPlayer player) {
        if (player == null || POLICIES.isEmpty()) return false;
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                if (e.getValue().inMatch(player)) return true;
            } catch (Throwable t) {
                fail(e.getKey(), "inMatch", t);
            }
        }
        return false;
    }

    public static boolean canHarm(Entity attacker, Entity victim) {
        if (attacker == null || victim == null || POLICIES.isEmpty()) return true;
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                if (!e.getValue().canHarm(attacker, victim)) return false;
            } catch (Throwable t) {
                fail(e.getKey(), "canHarm", t);
            }
        }
        return true;
    }

    public static boolean mayAlter(ServerLevel level, BlockPos pos, @Nullable Entity actor) {
        if (POLICIES.isEmpty()) return true;
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                if (!e.getValue().mayAlter(level, pos, actor)) return false;
            } catch (Throwable t) {
                fail(e.getKey(), "mayAlter", t);
            }
        }
        return true;
    }

    /** Whether every host lets fire nobody is behind take hold at {@code pos} ({@link MatchPolicy#fireMayTakeHold}). @since 0.1.91 */
    public static boolean fireMayTakeHold(ServerLevel level, BlockPos pos) {
        if (POLICIES.isEmpty()) return true;
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                if (!e.getValue().fireMayTakeHold(level, pos)) return false;
            } catch (Throwable t) {
                fail(e.getKey(), "fireMayTakeHold", t);
            }
        }
        return true;
    }

    /** The first host's reason that owned ships aren't protected at this world position, null when they are. @since 0.1.44 */
    @Nullable
    public static Component shipsUnprotected(ServerLevel level, Vec3 worldPos) {
        if (POLICIES.isEmpty()) return null;
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                Component why = e.getValue().shipsUnprotected(level, worldPos);
                if (why != null) return why;
            } catch (Throwable t) {
                fail(e.getKey(), "shipsUnprotected", t);
            }
        }
        return null;
    }

    /** Whether any host is registered: with none, every question here answers "allowed". @since 0.1.91 */
    public static boolean any() {
        return !POLICIES.isEmpty();
    }

    /**
     * Whether something that spreads by itself (a liquid, its fire, what it dissolves) may reach into the chunk
     * {@code to}: nobody holds that land ({@link MatchPolicy#landHolder}), or it comes from a chunk of the same holder
     * ({@code from}, null when it comes from no place: a thrown jar), or the player who released it ({@code who}, null
     * when unknown) is one of the holders. Every host must agree. Two or three calls into each host: a caller in a
     * tick loop asks only when {@code from} and {@code to} differ and keeps the answer for a few seconds.
     * @since 0.1.91
     */
    public static boolean mayReach(ServerLevel level, ChunkPos to, @Nullable ChunkPos from, @Nullable UUID who) {
        if (POLICIES.isEmpty()) return true;
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                MatchPolicy policy = e.getValue();
                Object holder = policy.landHolder(level, to);
                if (holder == null) continue;
                if (from != null && holder.equals(policy.landHolder(level, from))) continue;
                if (who != null && policy.isLandHolder(level, holder, who)) continue;
                return false;
            } catch (Throwable t) {
                fail(e.getKey(), "mayReach", t);
            }
        }
        return true;
    }

    /**
     * The name of the game or match {@code player} is in ({@link MatchPolicy#matchName}): the first host that names one,
     * or null when none does (a host may still say {@link #inMatch}). For people: a friends list, a status line.
     * @since 0.1.123
     */
    @Nullable
    public static String matchName(ServerPlayer player) {
        if (player == null || POLICIES.isEmpty()) return null;
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                String name = e.getValue().matchName(player);
                if (name != null && !name.isBlank()) return name;
            } catch (Throwable t) {
                fail(e.getKey(), "matchName", t);
            }
        }
        return null;
    }

    /**
     * Whether a host holds {@code player} in a queue or a lobby, waiting for a game ({@link MatchPolicy#inQueue}).
     * @since 0.1.125
     */
    public static boolean inQueue(ServerPlayer player) {
        if (player == null || POLICIES.isEmpty()) return false;
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                if (e.getValue().inQueue(player)) return true;
            } catch (Throwable t) {
                fail(e.getKey(), "inQueue", t);
            }
        }
        return false;
    }

    /**
     * Whether every host lets {@code player} use {@code mechanic} right now ({@link MatchPolicy#mayUse}): asked by the
     * mod that owns the mechanic, on the server, before it lets the player act. A loop over the hosts with one cheap
     * question each; a caller in a tick loop may still keep the answer for a few ticks.
     * @since 0.1.92
     */
    public static boolean mayUse(ServerPlayer player, ResourceLocation mechanic) {
        if (player == null || mechanic == null || POLICIES.isEmpty()) return true;
        if (AdminBypass.active(player)) return true;
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                if (!e.getValue().mayUse(player, mechanic)) return false;
            } catch (Throwable t) {
                fail(e.getKey(), "mayUse", t);
            }
        }
        return true;
    }

    /**
     * {@link #mayUse(ServerPlayer, ResourceLocation)} for any body: a player is asked about as a player, any other
     * body through {@link MatchPolicy#mayUseBody} (a bot's body in a match, by its game's rules). With no host: allowed.
     * @since 0.1.161
     */
    public static boolean mayUse(Entity body, ResourceLocation mechanic) {
        if (body instanceof ServerPlayer player) return mayUse(player, mechanic);
        if (body == null || mechanic == null || POLICIES.isEmpty() || body.level().isClientSide) return true;
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                if (!e.getValue().mayUseBody(body, mechanic)) return false;
            } catch (Throwable t) {
                fail(e.getKey(), "mayUseBody", t);
            }
        }
        return true;
    }

    /**
     * The first host's number for {@code setting} for this player ({@link MatchPolicy#tuning}), or NaN when no host
     * sets one (then the mod's own value holds). A host's answer that is not finite counts as none.
     * @since 0.1.95
     */
    public static double tuning(ServerPlayer player, ResourceLocation setting) {
        if (player == null || setting == null || POLICIES.isEmpty()) return Double.NaN;
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                double v = e.getValue().tuning(player, setting);
                if (Double.isFinite(v)) return v;
            } catch (Throwable t) {
                fail(e.getKey(), "tuning", t);
            }
        }
        return Double.NaN;
    }

    /**
     * The players a host lets see a mark the player makes ({@link MatchPolicy#markAudience}), or null when no host
     * has a say. The first host that answers decides.
     * @since 0.1.95
     */
    @Nullable
    public static java.util.Collection<ServerPlayer> markAudience(ServerPlayer player) {
        if (player == null || POLICIES.isEmpty()) return null;
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                java.util.Collection<ServerPlayer> audience = e.getValue().markAudience(player);
                if (audience != null) return audience;
            } catch (Throwable t) {
                fail(e.getKey(), "markAudience", t);
            }
        }
        return null;
    }

    /**
     * Whether two bodies are on one side right now ({@link MatchPolicy#allied}): the first host that has a say answers;
     * null when none has (the asking mod keeps its own idea of allies then).
     * @since 0.1.95
     */
    @Nullable
    public static Boolean allied(Entity a, Entity b) {
        if (a == null || b == null || POLICIES.isEmpty()) return null;
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                Boolean answer = e.getValue().allied(a, b);
                if (answer != null) return answer;
            } catch (Throwable t) {
                fail(e.getKey(), "allied", t);
            }
        }
        return null;
    }

    /**
     * Whether a host wants Camafy's login protection for {@code player} ({@link MatchPolicy#loginProtection}): the first
     * host that has a say answers; null when none has (Camafy protects them then).
     * @since 0.1.129
     */
    @Nullable
    public static Boolean loginProtection(ServerPlayer player) {
        if (player == null || POLICIES.isEmpty()) return null;
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                Boolean answer = e.getValue().loginProtection(player);
                if (answer != null) return answer;
            } catch (Throwable t) {
                fail(e.getKey(), "loginProtection", t);
            }
        }
        return null;
    }

    /**
     * Whether Camafy's combat tags may hold for {@code player} now ({@link MatchPolicy#combatTags}): false when any host
     * says {@code FALSE}, true otherwise.
     * @since 0.1.134
     */
    public static boolean combatTags(ServerPlayer player) {
        if (player == null || POLICIES.isEmpty()) return true;
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                if (Boolean.FALSE.equals(e.getValue().combatTags(player))) return false;
            } catch (Throwable t) {
                fail(e.getKey(), "combatTags", t);
            }
        }
        return true;
    }

    /**
     * Asks the hosts to take {@code player} out of the match, queue or lobby they hold them in, the way each host's own
     * leave does ({@link MatchPolicy#leaveMatch}): true when one did. Server thread.
     * @since 0.1.134
     */
    public static boolean leaveMatch(ServerPlayer player) {
        if (player == null || POLICIES.isEmpty()) return false;
        boolean left = false;
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                left |= e.getValue().leaveMatch(player);
            } catch (Throwable t) {
                fail(e.getKey(), "leaveMatch", t);
            }
        }
        return left;
    }

    /**
     * The match {@code player} is in, as a place others could be brought into ({@link MatchPolicy#room}): the first
     * host that names one, or null (in no match, or in one that never takes another this way). Server thread.
     * @since 0.1.161
     */
    @Nullable
    public static MatchRoom roomOf(ServerPlayer player) {
        if (player == null || POLICIES.isEmpty()) return null;
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                MatchRoom room = e.getValue().room(player);
                if (room != null) return room;
            } catch (Throwable t) {
                fail(e.getKey(), "room", t);
            }
        }
        return null;
    }

    /**
     * Brings {@code guest} into the match {@code host} is in, through the host mod that holds {@code host} there
     * ({@link MatchPolicy#bring}): null when the guest is in it, else why not ("Spleef is full"). A guest who is in
     * another match is not moved: take them out first ({@link #leaveMatch}, at their own choice). Server thread.
     * <pre>{@code
     * MatchRoom room = MatchPolicies.roomOf(leader);
     * if (room != null && room.takesOne()) {
     *     String why = MatchPolicies.bring(member, leader);   // null: the member is in the leader's game
     * }
     * }</pre>
     * @since 0.1.161
     */
    @Nullable
    public static String bring(ServerPlayer guest, ServerPlayer host) {
        if (guest == null || host == null) return "nobody to bring";
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                if (e.getValue().room(host) == null) continue;
                return e.getValue().bring(guest, host);
            } catch (Throwable t) {
                fail(e.getKey(), "bring", t);
                return "that game couldn't take them";
            }
        }
        return "there is no game to join";
    }

    /**
     * Whether a host holds {@code a} and {@code b} in one match ({@link MatchPolicy#sameMatch}).
     * @since 0.1.161
     */
    public static boolean sameMatch(ServerPlayer a, ServerPlayer b) {
        if (a == null || b == null || POLICIES.isEmpty()) return false;
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                if (e.getValue().sameMatch(a, b)) return true;
            } catch (Throwable t) {
                fail(e.getKey(), "sameMatch", t);
            }
        }
        return false;
    }

    private static void fail(ResourceLocation id, String what, Throwable t) {
        LogOnce.error(Camafy.LOGGER, "camafy-match-policy-" + id + "-" + what,
                "Match policy '{}' threw in {}; treating it as permissive", id, what, t);
    }

    /**
     * Whether any host holds {@code player}'s own inventory aside right now ({@link MatchPolicy#holdsInventory}): a mod
     * that gives items, or moves items from storage into the player's inventory, refuses or defers while this is true.
     * @since 0.1.134
     */
    public static boolean holdsInventory(ServerPlayer player) {
        if (player == null || POLICIES.isEmpty()) return false;
        if (AdminBypass.active(player)) return false;
        for (Map.Entry<ResourceLocation, MatchPolicy> e : POLICIES.entrySet()) {
            try {
                if (e.getValue().holdsInventory(player)) return true;
            } catch (Throwable t) {
                fail(e.getKey(), "holdsInventory", t);
            }
        }
        return false;
    }
}
