package net.camacraft.camafy.minigame;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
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

    private static void fail(ResourceLocation id, String what, Throwable t) {
        LogOnce.error(Camafy.LOGGER, "camafy-match-policy-" + id + "-" + what,
                "Match policy '{}' threw in {}; treating it as permissive", id, what, t);
    }
}
