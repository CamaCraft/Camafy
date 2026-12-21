package net.camacraft.camafy.minigame;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * A minigame host's rules, as other mods need to see them. Game Start registers one; mods that
 * hurt players or change blocks outside the normal damage/break events (Full Stop smashing blocks,
 * Nice Catch reeling a player, Grapple Unbound hooking one, Space Events cratering) and mods with their
 * own progression rules (JUDGE) ask {@link MatchPolicies} before acting.
 *
 * <p>Every method has a permissive default, so a host only overrides what it enforces.
 * Server thread only.
 */
public interface MatchPolicy {
    /** Whether {@code player} is currently in a match (JUDGE suspends its own rules while true). */
    default boolean inMatch(ServerPlayer player) {
        return false;
    }

    /** Whether {@code attacker} may harm or grab {@code victim} right now (pvp, grace, teams, safe regions). */
    default boolean canHarm(Entity attacker, Entity victim) {
        return true;
    }

    /** Whether the world at {@code pos} may be changed right now, optionally by {@code actor}. */
    default boolean mayAlter(ServerLevel level, BlockPos pos, @Nullable Entity actor) {
        return true;
    }

    /**
     * Whether fire nobody is behind may take hold at {@code pos} (a world or a shipyard position) right now: a ship
     * catching fire and going on burning, and the world cells its fire sets alight ({@code compat.vs.ShipFire}).
     * {@link #mayAlter} is asked for those cells too, but without an actor, which says nothing about fire. A host
     * whose places have a fire rule of their own answers here (CamaCraft Frontiers: a zone with fire spread off).
     * @since 0.1.91
     */
    default boolean fireMayTakeHold(ServerLevel level, BlockPos pos) {
        return true;
    }

    /**
     * Why owned ships' rules ({@code ships.ShipAccess}) don't hold at this world position, or null when they do: a
     * zone where everything may be fought over (CamaCraft Frontiers' Warzone). The reason is shown to players.
     * Asked per block (a ship across a zone line is protected only on its protected side).
     * @since 0.1.44
     */
    @Nullable
    default Component shipsUnprotected(ServerLevel level, Vec3 worldPos) {
        return null;
    }

    /**
     * Who holds the land of a chunk against changes nobody is present for (a claim's owner, a faction), or null when
     * nobody does. Any object with {@code equals}: two chunks with equal holders are one holder's land. Asked through
     * {@link MatchPolicies#mayReach} for what spreads by itself from one chunk into the next (a liquid, its fire); the
     * answer may be cached by the caller for a few seconds, so it is per chunk and never per block (finer areas
     * answer {@link #mayAlter}).
     * @since 0.1.91
     */
    @Nullable
    default Object landHolder(ServerLevel level, ChunkPos chunk) {
        return null;
    }

    /**
     * Whether the player {@code who} (online or not) is one of {@code holder}, an answer of {@link #landHolder}: what
     * they released may spread into that holder's land.
     * @since 0.1.91
     */
    default boolean isLandHolder(ServerLevel level, Object holder, UUID who) {
        return false;
    }

    /**
     * Whether {@code player} may use a mod's own way of moving or acting right now: a grappling hook
     * ({@code grappleunbound:grapple}), wall jumps and clings ({@code walljumpunbound:wall_jump}), the physgun
     * ({@code physgununbound:physgun}). The mod that owns the mechanic names it (its mod id as the namespace) and asks
     * {@link MatchPolicies#mayUse} before it lets the player act; a host answers no where its rules switch the
     * mechanic off (a minigame without grappling hooks, a zone without physguns). A host that knows nothing of a
     * mechanic allows it. Since 0.1.95 Camafy asks it itself for mods that cannot ask: Combat Roll
     * ({@code combatroll:roll}), Go Prone ({@code goprone:prone}), Carry On ({@code carryon:pickup}), Vein Mining
     * ({@code veinmining:vein_mine}), Multimine ({@code multimine:mine}), Waystones ({@code waystones:teleport}) and
     * Ping Wheel ({@code pingwheel:ping}); WallJump Unbound 1.1.2 asks {@code walljumpunbound:double_jump} besides.
     * Since 0.1.126 Camafy asks it for Xaero's Minimap ({@code xaerominimap:minimap}) and World Map
     * ({@code xaeroworldmap:world_map}): a refused player sees no minimap and can't open the world map.
     * @since 0.1.92
     */
    default boolean mayUse(ServerPlayer player, net.minecraft.resources.ResourceLocation mechanic) {
        return true;
    }

    /**
     * {@link #mayUse} for a body that is no player: a bot's body in a match, a mob a game spawned. Asked through
     * {@link MatchPolicies#mayUse(Entity, net.minecraft.resources.ResourceLocation)} by mods whose mechanic acts on any
     * body (Full Stop's {@code fullstop:phasing} and {@code fullstop:block_breaking}). A host that knows nothing of the
     * body or the mechanic allows it.
     * @since 0.1.161
     */
    default boolean mayUseBody(Entity body, net.minecraft.resources.ResourceLocation mechanic) {
        return true;
    }

    /**
     * Whether two bodies are on one side right now, as this host sees them: team mates of a match, a player and what
     * they summoned, a bot's body and its team. Null when the host has no say about either of them (neither takes part
     * in anything of its). Asked through {@link MatchPolicies#allied} by mods whose own idea of allies knows only the
     * game's scoreboard teams: whom a spell's friendly fire spares, whom a heal reaches ({@code compat.ironsspellbooks}).
     * Whether one may still hurt the other (a match with friendly fire) is {@link #canHarm}.
     * @since 0.1.95
     */
    @Nullable
    default Boolean allied(Entity a, Entity b) {
        return null;
    }

    /**
     * A number a host sets for how a player uses a mod's mechanic, or NaN to leave it to the mod and the player's
     * gear. The mod that owns the setting names it with its own id and reads it, as it asks {@link #mayUse}: the
     * double jumps WallJump Unbound gives a player who has no Double Jump enchantment
     * ({@code walljumpunbound:double_jumps}), Combat Roll's rolls ({@code combatroll:count}, {@code combatroll:distance},
     * {@code combatroll:recharge}, in seconds; {@code compat.combatroll.CombatRolls}). A host that knows nothing of a
     * setting answers NaN.
     * @since 0.1.95
     */
    default double tuning(ServerPlayer player, net.minecraft.resources.ResourceLocation setting) {
        return Double.NaN;
    }

    /**
     * Who sees a mark the player makes for others (a Ping Wheel ping, {@code compat.pingwheel.Pings}): the players a
     * host's rules let see it, or null to leave it to the mod's own rules (its channels and teams). An empty list is
     * nobody but the player. Asked once for each mark, on the server thread.
     * @since 0.1.95
     */
    @Nullable
    default java.util.Collection<ServerPlayer> markAudience(ServerPlayer player) {
        return null;
    }

    /**
     * The name of the game or match {@code player} is in right now, for people (a friends list saying where a friend
     * is), or null when this host holds them in none. Default: none. (0.1.123)
     */
    @Nullable
    default String matchName(ServerPlayer player) {
        return null;
    }

    /**
     * Whether {@code player} waits in a queue or a lobby of this host for a game to start (Game Start: a game's lobby
     * and countdown), as opposed to playing one. {@link #matchName} names the game either way. A friends list says
     * "waiting for Bed Wars"; joining a friend there is refused as in a match. Default: no. (0.1.125)
     */
    default boolean inQueue(ServerPlayer player) {
        return false;
    }

    /**
     * Whether Camafy's login protection ({@code protection.LoginProtection}) should hold for {@code player}, who has
     * just logged in, arrived from another server of a network or changed dimension: {@code FALSE} when this host's own
     * rules decide instead (its spawn protection, a game that puts players into play at once), {@code TRUE} to have it
     * hold, null to leave it to Camafy (the default: protected until in control). Asked once per arrival, on the
     * server thread; a host can still end a protection at any time with {@code LoginProtection.end}.
     * @since 0.1.129
     */
    @Nullable
    default Boolean loginProtection(ServerPlayer player) {
        return null;
    }

    /**
     * Whether Camafy's combat tags ({@code combat.Combat}, patch {@code combat_logging}) may hold for {@code player}
     * where they are now: {@code FALSE} where this host's rules have no fights that count (a hub, a lobby, a game whose
     * fights cost nothing), so no hit tags them, a tag they carry is dropped and they leave no body when they log out;
     * null for no opinion (the default). {@code TRUE} counts as no opinion. Asked on the server thread, whenever a tag
     * would be given and while one is held.
     * @since 0.1.134
     */
    @Nullable
    default Boolean combatTags(ServerPlayer player) {
        return null;
    }

    /**
     * Takes {@code player} out of the match, queue or lobby this host holds them in, the way the host's own leave does
     * (Game Start: the game's leave, their inventory given back), because they chose to go elsewhere (a party member who
     * follows their leader). True when this host held them and let them go; false when it holds them in nothing, or
     * keeps them (a jail). Server thread. Default: false.
     * @since 0.1.134
     */
    default boolean leaveMatch(ServerPlayer player) {
        return false;
    }

    /**
     * Whether this host holds {@code player}'s own inventory aside right now (Game Start: the hub, a game, a tutorial
     * keep a snapshot of the player's own items and give it back when they leave, clearing whatever the inventory then
     * holds). While true, an item another mod gives the player, or takes out of storage into their inventory (a kit, an
     * ender chest opened by command, a reward, a shop purchase, a trade), would be wiped or carried out of the game:
     * such mods refuse or keep the grant for later. Default: no. Asked on the server thread; must answer at once.
     * @since 0.1.134
     */
    default boolean holdsInventory(ServerPlayer player) {
        return false;
    }

    /**
     * The match this host holds {@code player} in as a participant, as a place others could be brought into
     * ({@link MatchRoom}: its name, whether it takes players now, how many more), or null when it holds them in none
     * that could ever take another (no match, a hub, an open-world event, a jail). Asked by a mod with parties before a
     * leader's party is brought into the leader's game. Server thread; must answer at once. Default: none.
     * @since 0.1.161
     */
    @Nullable
    default MatchRoom room(ServerPlayer player) {
        return null;
    }

    /**
     * Puts {@code guest} into the match this host holds {@code host} in, the way the host's own join does (Game Start:
     * the game's join, with its room limit, its rules' say and the guest's own things kept for later). Null when the
     * guest is in it now (or was already); else why not, in words that can follow the guest's name or stand alone
     * ("Spleef is full"). Only called for a host whose {@link #room} answered for {@code host}; a guest in another
     * match is taken out of it first by the caller ({@link #leaveMatch}), never here. Server thread.
     * @since 0.1.161
     */
    @Nullable
    default String bring(ServerPlayer guest, ServerPlayer host) {
        return "that game takes nobody this way";
    }

    /**
     * Whether this host holds {@code a} and {@code b} in one match (both playing it or waiting in its lobby), so that
     * bringing one to the other has nothing to do. Default: no.
     * @since 0.1.161
     */
    default boolean sameMatch(ServerPlayer a, ServerPlayer b) {
        return false;
    }
}
