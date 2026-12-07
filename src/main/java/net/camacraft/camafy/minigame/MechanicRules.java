package net.camacraft.camafy.minigame;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The rule names every host shares for other mods' mechanics (0.1.143): a rule ({@code grappling}, {@code wall_jump},
 * {@code karts}, ...) and the mechanics it switches, the ids those mods ask {@link MatchPolicies#mayUse} about. A host
 * that keeps rules by place or by game (Game Start's games and regions, CamaCraft Essentials' safe areas) reads the rule
 * of a mechanic here ({@link #ruleFor}) and answers {@code mayUse} from its own rule of that name, so one name means the
 * same in a game, a game's region and a standing area. A mechanic id is matched whole first, then by its namespace
 * alone ({@code grappleunbound} covers every {@code grappleunbound:*} the mod asks).
 *
 * <pre>{@code
 * String rule = MechanicRules.ruleFor(mechanic);      // "grappling" for grappleunbound:grapple
 * if (rule != null && !myRules.allows(rule, player)) return false;
 * }</pre>
 *
 * <p>Library code: a table, nothing happens until a host reads it. A mod with a mechanic of its own may {@link #define}
 * its rule at setup (any thread); a name defined again takes the newer description and adds its mechanics.
 */
public final class MechanicRules {
    /** A rule: its name, one line on what it switches (on: as the mod has it; off: refused), and the mechanic ids. */
    public record Rule(String name, String description, List<String> mechanics) {
    }

    private static final Map<String, Rule> RULES = new LinkedHashMap<>();
    private static final Map<String, String> BY_MECHANIC = new ConcurrentHashMap<>();

    static {
        define("grappling", "Grapple Unbound's grappling hooks can be thrown", "grappleunbound");
        define("wall_jump", "WallJump Unbound's wall jumps, clings and ledge grabs work", "walljumpunbound");
        define("double_jump", "WallJump Unbound's double jump works (the Double Jump enchantment's included)", "walljumpunbound:double_jump");
        define("combat_roll", "Combat Roll's roll works", "combatroll:roll");
        define("prone", "Go Prone's prone works", "goprone:prone");
        define("carry_on", "Carry On picks up blocks, mobs and players", "carryon:pickup");
        define("vein_mining", "Vein Mining breaks the blocks around one broken", "veinmining:vein_mine");
        define("multimine", "Multimine keeps digging progress between tries", "multimine:mine");
        define("waystones", "Waystones' teleports (waystones, warp stones, scrolls) work", "waystones:teleport");
        define("pinging", "Ping Wheel's pings reach others", "pingwheel:ping");
        define("physgun", "The physgun picks things up (Physgun Unbound)", "physgununbound");
        define("impact_physics", "Full Stop's impacts apply to the body: kinetic damage, g-forces, bounces", "fullstop");
        define("karts", "Automobility's vehicles (MKW Mobility's karts) can be mounted", "mkwmobility", "automobility");
        define("minimap", "Xaero's Minimap is drawn", "xaerominimap:minimap");
        define("world_map", "Xaero's World Map opens", "xaeroworldmap:world_map");
        define("graves", "A death leaves a grave with the items (Enigmatic Graves)", "enigmaticgraves:grave");
        define("flight", "CamaCraft Essentials' /fly holds (a host may also give flight where it is on)", "camaessentials:fly");
        define("speed_command", "CamaCraft Essentials' /speed holds", "camaessentials:speed");
        define("essentials_god", "CamaCraft Essentials' /god holds", "camaessentials:god");
        define("essentials_heal", "CamaCraft Essentials' /heal works", "camaessentials:heal");
        define("essentials_feed", "CamaCraft Essentials' /feed works", "camaessentials:feed");
        define("essentials_enderchest", "CamaCraft Essentials' /enderchest opens", "camaessentials:enderchest");
        define("essentials_kits", "CamaCraft Essentials' kits can be claimed", "camaessentials:kit");
        define("essentials_skull", "CamaCraft Essentials' /skull gives heads", "camaessentials:skull");
        define("economy_trading", "CamaCraft Economy's /trade between players works", "camaeconomy:trade");
        define("economy_shops", "CamaCraft Economy's server shops sell and buy", "camaeconomy:shop");
        define("economy_market", "CamaCraft Economy's market works", "camaeconomy:market");
    }

    private MechanicRules() {}

    /**
     * Defines (or adds to) the rule {@code name}: the mechanics it switches, as {@code namespace:path} ids or a bare
     * namespace for all of a mod's. A mechanic already given to another rule moves to this one.
     */
    public static synchronized void define(String name, String description, String... mechanics) {
        String key = name.trim().toLowerCase(Locale.ROOT);
        Rule had = RULES.get(key);
        List<String> list = new ArrayList<>(had == null ? List.of() : had.mechanics());
        for (String m : mechanics) {
            String id = m.trim().toLowerCase(Locale.ROOT);
            if (id.isEmpty()) continue;
            if (!list.contains(id)) list.add(id);
            BY_MECHANIC.put(id, key);
        }
        RULES.put(key, new Rule(key, description == null ? "" : description, List.copyOf(list)));
    }

    /** The rule that switches {@code mechanic} (its whole id, else its namespace), or null when no rule names it. */
    @Nullable
    public static String ruleFor(@Nullable ResourceLocation mechanic) {
        if (mechanic == null || BY_MECHANIC.isEmpty()) return null;
        String rule = BY_MECHANIC.get(mechanic.toString());
        return rule != null ? rule : BY_MECHANIC.get(mechanic.getNamespace());
    }

    @Nullable
    public static synchronized Rule rule(@Nullable String name) {
        return name == null ? null : RULES.get(name.trim().toLowerCase(Locale.ROOT));
    }

    /** Every rule, in the order they were defined. */
    public static synchronized List<Rule> all() {
        return List.copyOf(RULES.values());
    }
}
