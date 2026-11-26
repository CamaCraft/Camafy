package net.camacraft.camafy.compat.xaero;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.minigame.MatchPolicies;
import net.camacraft.camafy.minigame.MechanicGates;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Xaero's Minimap and World Map under a host's rules: a player can be refused the minimap ({@code xaerominimap:minimap})
 * and the world map ({@code xaeroworldmap:world_map}) through {@link MatchPolicies#mayUse}, and has both back as soon as
 * the host lets them.
 *
 * <p>The lever is Xaero's own: both mods register status effects for servers to switch them off with
 * ({@code xaerominimap:no_minimap}, {@code xaeroworldmap:no_world_map}; {@code register_minimap_status_effects} and
 * {@code register_status_effects} in their {@code common.cfg}, on by default). The client asks for its own player's
 * effects before it draws the minimap, before the minimap's toggle key changes anything and before the world map
 * screen draws the map, so a refused player gets the effect from the server: hidden (no particles, no HUD icon),
 * ambient, and not cured by milk. It lasts {@link #DURATION} ticks and is topped up while the refusal holds, so it
 * runs out by itself on a server that stops asking (a crash, Camafy taken out); a lifted refusal takes it off at once,
 * and so does a login while nothing refuses. Only Camafy's own effect is ever taken off: one a command or another mod
 * gave (never ambient and hidden together) is left alone. The player's own minimap settings are never touched.
 *
 * <p>The world map's screen still opens under the effect, with Xaero's line that a potion effect disables it; Camafy's
 * client stands between the key (or the minimap's menus) and that screen instead
 * ({@code client.compat.xaero.XaeroMapsClient}), told of the refusal through {@link MechanicGates}.
 *
 * <p>Looked at twice a second for each online player while a host is registered or someone carries the effect, and
 * at once on a login, a respawn and a change of world; nothing at all without a host. Switch:
 * {@code -Dcamafy.xaeroMapRules=false}. With a mod missing nothing is done for it; with its effect not registered
 * (the server's config turned the effects off) one log line, and that map can't be refused by the server.
 *
 * @since 0.1.126
 */
public final class XaeroMapRules {
    public static final ResourceLocation MINIMAP = new ResourceLocation("xaerominimap", "minimap");
    public static final ResourceLocation WORLD_MAP = new ResourceLocation("xaeroworldmap", "world_map");
    static final ResourceLocation NO_MINIMAP = new ResourceLocation("xaerominimap", "no_minimap");
    static final ResourceLocation NO_WORLD_MAP = new ResourceLocation("xaeroworldmap", "no_world_map");

    private static final boolean SWITCHED_ON = !"false".equals(System.getProperty("camafy.xaeroMapRules"));
    private static final int LOOK_TICKS = 10;
    /** How long Camafy's effect lasts (ticks): long enough to be topped up rarely, short enough to run out by itself. */
    static final int DURATION = 600;
    /** Topped up when less than this is left (ticks): one effect packet every ten seconds while a refusal holds. */
    private static final int TOP_UP_BELOW = 400;

    /** One of the two maps: its mechanic, its effect and whether its mod is there. */
    private record Map(ResourceLocation mechanic, ResourceLocation effectId, String[] mods) {}

    private static final Map MINI = new Map(MINIMAP, NO_MINIMAP, new String[] {"xaerominimap", "xaerominimapfair"});
    private static final Map WORLD = new Map(WORLD_MAP, NO_WORLD_MAP, new String[] {"xaeroworldmap"});

    private static final java.util.List<Map> ACTIVE = new ArrayList<>();
    private static final java.util.Map<ResourceLocation, MobEffect> EFFECTS = new java.util.HashMap<>();
    private static final Set<ResourceLocation> MISSING = new HashSet<>();
    /** Players who carry an effect of Camafy's (server thread). */
    private static final Set<UUID> HELD = new HashSet<>();
    private static boolean registered;

    private XaeroMapRules() {}

    /** Called once from Camafy's mod constructor, on either side. */
    public static synchronized void init(IEventBus forge) {
        if (registered || !SWITCHED_ON) return;
        for (Map map : new Map[] {MINI, WORLD}) {
            if (ModPresence.anyLoaded(map.mods)) ACTIVE.add(map);
        }
        if (ACTIVE.isEmpty()) return;
        registered = true;
        for (Map map : ACTIVE) MechanicGates.clientDecides(map.mechanic);
        forge.addListener(XaeroMapRules::onServerTick);
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> lookNow(e.getEntity()));
        forge.addListener((PlayerEvent.PlayerRespawnEvent e) -> lookNow(e.getEntity()));
        forge.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> lookNow(e.getEntity()));
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> HELD.remove(e.getEntity().getUUID()));
        if (FMLEnvironment.dist.isClient()) net.camacraft.camafy.client.compat.xaero.XaeroMapsClient.init(forge);
    }

    /** Whether the rules reach this map on this side (its mod is loaded and the switch is on). */
    public static boolean covers(ResourceLocation mechanic) {
        for (Map map : ACTIVE) if (map.mechanic.equals(mechanic)) return true;
        return false;
    }

    /** Whether the server refuses this player the mechanic now (by the hosts' answer). Server thread. */
    public static boolean refused(ServerPlayer player, ResourceLocation mechanic) {
        return SWITCHED_ON && covers(mechanic) && !MatchPolicies.mayUse(player, mechanic);
    }

    /** Whether the effect on a player is Camafy's own: ambient and hidden, which no command and no beacon gives. */
    public static boolean ours(@Nullable MobEffectInstance instance) {
        return instance != null && instance.isAmbient() && !instance.isVisible() && !instance.showIcon()
                && instance.getDuration() >= 0 && instance.getDuration() <= DURATION;
    }

    private static void lookNow(net.minecraft.world.entity.player.Player player) {
        if (player instanceof ServerPlayer p && !p.level().isClientSide()) look(p, true);
    }

    private static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.getTickCount() % LOOK_TICKS != 0) return;
        if (HELD.isEmpty() && !MatchPolicies.any()) return;
        for (ServerPlayer player : new ArrayList<>(server.getPlayerList().getPlayers())) look(player, false);
    }

    /** Gives or takes Camafy's effects as the hosts answer now; {@code thorough} also looks for one nobody recorded (a login). */
    private static void look(ServerPlayer player, boolean thorough) {
        boolean holds = false;
        for (Map map : ACTIVE) {
            MobEffect effect = effect(map);
            if (effect == null) continue;
            MobEffectInstance current = player.getEffect(effect);
            if (!MatchPolicies.mayUse(player, map.mechanic)) {
                holds |= give(player, effect, current);
            } else if (ours(current) && (thorough || HELD.contains(player.getUUID()))) {
                player.removeEffect(effect);
            }
        }
        if (holds) HELD.add(player.getUUID());
        else HELD.remove(player.getUUID());
    }

    /** Puts Camafy's effect on, or tops it up; true when the player then carries one of Camafy's. */
    private static boolean give(ServerPlayer player, MobEffect effect, @Nullable MobEffectInstance current) {
        if (current != null && !ours(current)) return false;   // someone else's: it already switches the map off
        if (current != null && current.getDuration() >= TOP_UP_BELOW) return true;
        MobEffectInstance instance = new MobEffectInstance(effect, DURATION, 0, true, false, false);
        instance.setCurativeItems(new ArrayList<>());   // milk does not take it
        player.addEffect(instance);
        return ours(player.getEffect(effect));
    }

    @Nullable
    private static MobEffect effect(Map map) {
        MobEffect effect = EFFECTS.get(map.effectId);
        if (effect != null || MISSING.contains(map.effectId)) return effect;
        effect = ForgeRegistries.MOB_EFFECTS.getValue(map.effectId);
        if (effect == null) {
            MISSING.add(map.effectId);
            Camafy.LOGGER.warn("[Camafy] Xaero's effect {} is not registered (its common.cfg has the status effects off?): {} can't be switched off by a host here",
                    map.effectId, map.mechanic);
            return null;
        }
        EFFECTS.put(map.effectId, effect);
        return effect;
    }
}
