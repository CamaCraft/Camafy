package net.camacraft.camafy.compat.champions;

import net.camacraft.camafy.Camafy;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * Champions follows Majrusz's Progressive Difficulty (0.1.109). Champions has one spawn chance for the whole world and
 * its tiers know no stage; Majrusz's stages are per player (the pack's {@code majruszsdifficulty.json}: Expert in the
 * Nether, Master at the dragon). Every champion Champions is about to make passes Champions' own spawn event
 * ({@code ChampionEvents.SPAWN}); here it is kept or refused by the stage of the player nearest the mob
 * ({@code GameStageHelper.determineGameStage}, the stage Majrusz itself uses for that mob): at each stage only a
 * share of the attempts is kept ({@code [champions] normalShare, expertShare, masterShare}) and no tier above the
 * stage's cap ({@code normalMaxTier, expertMaxTier, masterMaxTier}). A refused attempt leaves an ordinary mob, so
 * before Expert champions are fewer and weaker, and Master has the most and the strongest. Champions' own
 * {@code spawnChance} (in each world's {@code serverconfig\champions-server.toml}) is the most there can be.
 *
 * <p>Both mods are reached by name (no compile dependency). Without either, with {@code [champions]
 * followDifficultyStages} off or {@code -Dcamafy.championStages=false}, Champions is left as it is.
 */
public final class ChampionStages {
    private static volatile boolean registered;
    private static Method determineStage;
    private static Method ordinalOf;

    private ChampionStages() {}

    public static void init(IEventBus bus) {
        if (!ChampionStagesConfig.enabled()) return;
        ModList mods = ModList.get();
        if (mods == null || !mods.isLoaded("champions") || !mods.isLoaded("majruszsdifficulty")) return;
        bus.addListener((ServerAboutToStartEvent e) -> register());
    }

    /** Hooks Champions' spawn event once, when the first server starts (every mod is loaded by then). */
    private static synchronized void register() {
        if (registered) return;
        registered = true;
        try {
            ClassLoader loader = ChampionStages.class.getClassLoader();
            Class<?> helper = Class.forName("com.majruszsdifficulty.gamestage.GameStageHelper", true, loader);
            determineStage = helper.getMethod("determineGameStage", net.minecraft.world.level.Level.class, net.minecraft.world.phys.Vec3.class);
            ordinalOf = Class.forName("com.majruszsdifficulty.gamestage.GameStage", true, loader).getMethod("getOrdinal");
            Class<?> events = Class.forName("top.theillusivec4.champions.api.event.ChampionEvents", true, loader);
            Object spawn = events.getField("SPAWN").get(null);
            Class<?> callback = Class.forName("top.theillusivec4.champions.api.event.ChampionEvents$SpawnCallback", true, loader);
            Class<?> result = Class.forName("dev.architectury.event.EventResult", true, loader);
            Object pass = result.getMethod("pass").invoke(null);
            Object refuse = result.getMethod("interruptFalse").invoke(null);
            Method entityOf = Class.forName("top.theillusivec4.champions.api.champion.Champion", true, loader).getMethod("entity");
            Method levelOf = Class.forName("top.theillusivec4.champions.api.champion.ChampionTier", true, loader).getMethod("level");
            Object listener = Proxy.newProxyInstance(loader, new Class<?>[]{callback}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "onSpawn":
                        return keep((LivingEntity) entityOf.invoke(args[0]), (int) levelOf.invoke(args[1])) ? pass : refuse;
                    case "hashCode":
                        return System.identityHashCode(proxy);
                    case "equals":
                        return proxy == args[0];
                    case "toString":
                        return "Camafy's champion stages";
                    default:
                        return null;
                }
            });
            Class.forName("dev.architectury.event.Event", true, loader).getMethod("register", Object.class).invoke(spawn, listener);
            Camafy.LOGGER.info("Champions follows Majrusz's difficulty stages (shares {}/{}/{}, tiers up to {}/{}/{})",
                    ChampionStagesConfig.share(0), ChampionStagesConfig.share(1), ChampionStagesConfig.share(2),
                    ChampionStagesConfig.maxTier(0), ChampionStagesConfig.maxTier(1), ChampionStagesConfig.maxTier(2));
        } catch (Throwable e) {
            Camafy.LOGGER.warn("Champions or Majrusz's Progressive Difficulty changed; champions keep Champions' own rules: {}", e.toString());
        }
    }

    /** Whether a champion of {@code tier} may be made of {@code mob} at the stage of the player nearest it. */
    public static boolean keep(LivingEntity mob, int tier) {
        if (!ChampionStagesConfig.on()) return true;
        int stage;
        try {
            stage = Math.min(2, Math.max(0, (int) ordinalOf.invoke(determineStage.invoke(null, mob.level(), mob.position()))));
        } catch (Throwable e) {
            return true;
        }
        if (tier > ChampionStagesConfig.maxTier(stage)) return false;
        double share = ChampionStagesConfig.share(stage);
        return share >= 1.0 || mob.getRandom().nextDouble() < share;
    }
}
