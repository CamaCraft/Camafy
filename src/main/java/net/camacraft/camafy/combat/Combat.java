package net.camacraft.camafy.combat;

import net.camacraft.camafy.Camafy;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TraceableEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityTeleportEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Combat tags: a player who hurts another player, or is hurt by one, is <em>in combat</em> for {@code combat.tagSeconds}
 * (the owner's rules, 2026-10-24). Arrows, potions, TNT a player lit and a pet's bites count as their player's; mobs never
 * tag. While in combat a player can't use the network's hub portals, {@code /hub} or transfers (CamaCraft Networking asks
 * {@link #refusal}), can't be teleported by commands or Waystones, and logging out leaves a body ({@link CombatBodies}).
 * Ender pearls, chorus fruit and elytra stay allowed unless switched off. {@code [combat]} in {@code camafy-common.toml},
 * every value also settable in game ({@code /combat config}). Server thread only.
 * @since 0.1.51
 */
public final class Combat {
    /** Tagged players: when their tag ends, in the overworld's game time. */
    private static final Map<UUID, Long> TAGS = new ConcurrentHashMap<>();
    private static MinecraftServer server;
    private static int ticks;

    private Combat() {}

    public static void init(IEventBus forge) {
        forge.addListener(EventPriority.LOWEST, false, LivingAttackEvent.class, Combat::onAttack);
        forge.addListener(EventPriority.LOWEST, (LivingDeathEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) TAGS.remove(p.getUUID());
        });
        forge.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END) tick(e.getServer());
        });
        forge.addListener((TickEvent.PlayerTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END && e.player instanceof ServerPlayer p && p.isFallFlying()
                    && !CombatConfig.allowElytra() && isTagged(p)) {
                p.stopFallFlying();
            }
        });
        forge.addListener(EventPriority.HIGH, false, EntityTeleportEvent.class, Combat::onTeleport);
        forge.addListener(EventPriority.HIGH, false, EntityTravelToDimensionEvent.class, e -> {
            if (e.getEntity() instanceof ServerPlayer p && CombatConfig.blockDimensionTravel() && isTagged(p)) {
                e.setCanceled(true);
                p.displayClientMessage(refusal(p), true);
            }
        });
        forge.addListener(EventPriority.HIGH, false, CommandEvent.class, Combat::onCommand);
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) CombatBodies.leave(p);
        });
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) CombatBodies.rejoin(p);
        });
        forge.addListener((ServerStoppedEvent e) -> {
            TAGS.clear();
            server = null;
        });
        CombatBodies.init(forge);
        hookWaystones(forge);
    }

    // ---- the API ---------------------------------------------------------------------------------------------

    /** Whether {@code player} is in combat now. */
    public static boolean isTagged(ServerPlayer player) {
        return ticksLeft(player) > 0;
    }

    /** The seconds {@code player} stays in combat, 0 when not. */
    public static int secondsLeft(ServerPlayer player) {
        long t = ticksLeft(player);
        return t <= 0 ? 0 : (int) ((t + 19) / 20);
    }

    /** Puts {@code player} in combat for {@code combat.tagSeconds}, or longer if they already are. */
    public static void tag(ServerPlayer player) {
        tag(player, CombatConfig.tagSeconds());
    }

    /** Puts {@code player} in combat for at least {@code seconds}. */
    public static void tag(ServerPlayer player, int seconds) {
        if (!CombatConfig.enabled() || !tagsAllowed(player)) return;
        server = player.server;
        long until = now(player.server) + seconds * 20L;
        TAGS.merge(player.getUUID(), until, Math::max);
    }

    /** Ends {@code player}'s combat now. */
    public static void untag(ServerPlayer player) {
        if (TAGS.remove(player.getUUID()) != null) ended(player);
    }

    /**
     * Why {@code player} may not travel (a portal, {@code /hub}, a server transfer, a teleport) right now, or null when
     * they may: shown to the player as it is. A staff member with {@code /adminbypass} on may always (0.1.161).
     */
    @Nullable
    public static Component refusal(ServerPlayer player) {
        int s = secondsLeft(player);
        if (s <= 0) return null;
        if (net.camacraft.camafy.minigame.AdminBypass.active(player)) return null; // 0.1.161: staff with /adminbypass on are not held by the timer
        return Component.translatableWithFallback("camafy.combat.refused", "You can't do that while in combat (%s s left)", s)
                .withStyle(ChatFormatting.RED);
    }

    /** The player behind a hit: the attacker, a projectile's or a pet's owner, the lighter of TNT, a vehicle's driver. */
    @Nullable
    public static ServerPlayer attacker(DamageSource source) {
        Entity e = source.getEntity() != null ? source.getEntity() : source.getDirectEntity();
        for (int depth = 0; e != null && depth < 4; depth++) {
            if (e instanceof ServerPlayer p) return p;
            Entity next = null;
            if (e instanceof Projectile pr) next = pr.getOwner();
            else if (e instanceof OwnableEntity o) next = o.getOwner();
            else if (e instanceof TraceableEntity t) next = t.getOwner();
            if (next == null && e.getControllingPassenger() instanceof ServerPlayer driver) next = driver;
            e = next;
        }
        return null;
    }

    // ---- internals -------------------------------------------------------------------------------------------

    /** Whether a hit of or by this player counts (no creative or spectator players, no fake ones unless allowed). */
    static boolean counts(ServerPlayer p) {
        if (p.isCreative() || p.isSpectator() || !p.isAlive()) return false;
        return !(p instanceof FakePlayer) || CombatConfig.fakePlayersTag();
    }

    static long now(MinecraftServer s) {
        return s.overworld().getGameTime();
    }

    static long ticksLeft(ServerPlayer player) {
        Long until = TAGS.get(player.getUUID());
        if (until == null) return 0;
        if (!tagsAllowed(player)) {
            // where a host has no fights that count (a hub: MatchPolicy.combatTags), a tag carried in is dropped
            if (TAGS.remove(player.getUUID()) != null) ended(player);
            return 0;
        }
        return until - now(player.server);
    }

    /**
     * Whether combat tags may hold for {@code player} where they are now: no host's rules say otherwise
     * ({@code MatchPolicy.combatTags}, 0.1.134; Game Start's hub, a game with its rule {@code combat_tags} off).
     */
    static boolean tagsAllowed(ServerPlayer player) {
        return net.camacraft.camafy.minigame.MatchPolicies.combatTags(player);
    }

    /** The end of {@code player}'s tag in game time, or 0. */
    static long tagEnd(UUID player) {
        Long until = TAGS.get(player);
        return until == null ? 0 : until;
    }

    static void restore(UUID player, long until) {
        TAGS.merge(player, until, Math::max);
    }

    private static void onAttack(LivingAttackEvent e) {
        if (!CombatConfig.enabled() || e.getAmount() <= 0 || e.getEntity().level().isClientSide) return;
        if (!(e.getEntity() instanceof ServerPlayer victim)) return;
        ServerPlayer attacker = attacker(e.getSource());
        if (attacker == null || attacker == victim || !counts(attacker) || !counts(victim)) return;
        tag(attacker);
        tag(victim);
    }

    private static void onTeleport(EntityTeleportEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !isTagged(p)) return;
        boolean refuse;
        if (e instanceof EntityTeleportEvent.EnderPearl) refuse = !CombatConfig.allowEnderPearls();
        else if (e instanceof EntityTeleportEvent.ChorusFruit) refuse = !CombatConfig.allowChorusFruit();
        else if (e instanceof EntityTeleportEvent.TeleportCommand || e instanceof EntityTeleportEvent.SpreadPlayersCommand) {
            refuse = CombatConfig.blockTeleportCommands();
        } else refuse = false;
        if (!refuse) return;
        e.setCanceled(true);
        p.displayClientMessage(refusal(p), true);
    }

    private static void onCommand(CommandEvent e) {
        if (!CombatConfig.enabled() || !CombatConfig.blockTeleportCommands() || TAGS.isEmpty()) return;
        if (!(e.getParseResults().getContext().getSource().getEntity() instanceof ServerPlayer p) || !isTagged(p)) return;
        String[] words = e.getParseResults().getReader().getString().trim().toLowerCase(Locale.ROOT).split("\\s+");
        var blocked = CombatConfig.blockedCommands();
        for (int i = 0; i < words.length; i++) {
            boolean head = i == 0 || "run".equals(words[i - 1]);
            if (head && blocked.contains(words[i].replaceFirst("^/", ""))) {
                e.setCanceled(true);
                p.sendSystemMessage(refusal(p));
                return;
            }
        }
    }

    private static void tick(MinecraftServer s) {
        server = s;
        if (++ticks % 20 != 0) return;
        CombatBodies.tick(s);
        if (TAGS.isEmpty()) return;
        long now = now(s);
        TAGS.entrySet().removeIf(entry -> {
            ServerPlayer p = s.getPlayerList().getPlayer(entry.getKey());
            long left = entry.getValue() - now;
            if (left <= 0 || (p != null && !tagsAllowed(p))) {
                if (p != null) ended(p);
                return true;
            }
            // a tag of a player who left stays while their body does (the body keeps its own end)
            if (p != null && CombatConfig.showTimer()) {
                int secs = (int) ((left + 19) / 20);
                p.displayClientMessage(Component.translatableWithFallback("camafy.combat.tagged", "In combat: %s s", secs)
                        .withStyle(ChatFormatting.RED), true);
            }
            return false;
        });
    }

    private static void ended(ServerPlayer p) {
        if (CombatConfig.showTimer()) {
            p.displayClientMessage(Component.translatableWithFallback("camafy.combat.ended", "You are no longer in combat")
                    .withStyle(ChatFormatting.GREEN), true);
        }
    }

    /** Waystones' teleports (Balm events on Forge's bus), refused for a player in combat; by name, only with Waystones. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void hookWaystones(IEventBus forge) {
        if (!ModList.get().isLoaded("waystones")) return;
        try {
            Class pre = Class.forName("net.blay09.mods.waystones.api.WaystoneTeleportEvent$Pre");
            Method context = pre.getMethod("getContext");
            Method entity = context.getReturnType().getMethod("getEntity");
            forge.addListener(EventPriority.HIGH, false, pre, (java.util.function.Consumer) ev -> {
                if (!CombatConfig.blockTeleportCommands()) return;
                try {
                    if (entity.invoke(context.invoke(ev)) instanceof ServerPlayer p && isTagged(p)) {
                        ((Event) ev).setCanceled(true);
                        p.displayClientMessage(refusal(p), true);
                    }
                } catch (ReflectiveOperationException | RuntimeException ex) {
                    Camafy.LOGGER.debug("Camafy: couldn't judge a Waystones teleport: {}", ex.toString());
                }
            });
        } catch (ReflectiveOperationException | LinkageError ex) {
            Camafy.LOGGER.info("Camafy: Waystones' teleport event wasn't found ({}); waystones aren't stopped in combat", ex.toString());
        }
    }
}
