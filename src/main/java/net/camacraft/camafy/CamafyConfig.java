package net.camacraft.camafy;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * Camafy's own settings, in {@code config/camafy-common.toml} (the weight model has its own
 * {@code camafy-weight.toml}): Valkyrien Skies, since 0.1.21 Thirst Was Taken and since 0.1.22 liquids. COMMON rather
 * than per-world SERVER, because some settings act when a server starts, before any world's server
 * config is read, and the client reads the drinking ones too.
 *
 * @since 0.1.8
 */
public final class CamafyConfig {
    private CamafyConfig() {}

    public static final String FILE_NAME = "camafy-common.toml";

    static final ForgeConfigSpec SPEC;
    private static final ForgeConfigSpec.BooleanValue AD_ASTRA_SHIP_GRAVITY;
    private static final ForgeConfigSpec.BooleanValue SCALED_SHIP_FIXES;
    private static final ForgeConfigSpec.BooleanValue CONTACT_GOVERNOR;
    private static final ForgeConfigSpec.DoubleValue CONTACT_GOVERNOR_MARGIN;
    private static final ForgeConfigSpec.BooleanValue MOVING_PISTONS_PASS_THROUGH;
    private static final ForgeConfigSpec.BooleanValue REDSTONE_BRIDGE;
    private static final ForgeConfigSpec.DoubleValue REDSTONE_BRIDGE_HYSTERESIS;
    private static final ForgeConfigSpec.BooleanValue WEIGHTLESS_LIGHT_BLOCKS;
    private static final ForgeConfigSpec.BooleanValue SHIPYARD_READS_DONT_LOAD;
    private static final ForgeConfigSpec.BooleanValue C2ME_STORAGE_THREADS_ALWAYS_WAKE;
    private static final ForgeConfigSpec.BooleanValue SHIPYARD_CHUNKS_GENERATE_ALONE;
    private static final ForgeConfigSpec.BooleanValue SHIPYARD_CHUNKS_WITHOUT_HALO;
    private static final ForgeConfigSpec.BooleanValue SHIPS_SMOTHER_FIRE;
    private static final ForgeConfigSpec.BooleanValue SHIPS_CATCH_FIRE;
    private static final ForgeConfigSpec.BooleanValue LIQUID_COATINGS;
    private static final ForgeConfigSpec.BooleanValue HAND_DRINKING;
    private static final ForgeConfigSpec.BooleanValue HAND_DRINKING_WITHOUT_THIRST;
    private static final ForgeConfigSpec.IntValue HAND_DRINKING_COOLDOWN;
    private static final ForgeConfigSpec.BooleanValue FLUID_LOGGING;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.comment("Valkyrien Skies").push("valkyrienSkies");
        AD_ASTRA_SHIP_GRAVITY = b.comment(
                        "Valkyrien Skies ships fall at Ad Astra's gravity: none in its orbits, 1.622 m/s^2 on the Moon, and so on",
                        "for every planet in Ad Astra's data, addon planets included. Without this, Valkyrien Skies gives every",
                        "dimension without a vs_dimension_parameters datapack entry Earth's gravity, and Ad Astra ships none.",
                        "Set when the server starts. A dimension that already has a vs_dimension_parameters entry (from any",
                        "datapack), VS Genesis's space and dimensions VLib has settings for are left alone. The server log lists",
                        "what was set. Takes effect on the next server start.")
                .define("adAstraShipGravity", true);
        SCALED_SHIP_FIXES = b.comment(
                        "Corrections to Valkyrien Skies 2.4.11's physics for scaled ships (/vs scale, VS Genesis's space): below",
                        "scale 1 VS's air drag (computed for the ship at full size, which flings a small ship that spins or rolls)",
                        "is replaced by the drag of the scaled hull, and pushes Camafy applies at a point on a scaled ship act at the",
                        "scaled lever arm. Off: VS's own behaviour. Other VS builds are always left alone.")
                .define("scaledShipFixes", true);
        CONTACT_GOVERNOR = b.comment(
                        "A physics step in which a ship touched terrain or another ship (or took a collision impulse) may not leave",
                        "it with more energy than it had, beyond the margin below: contacts only give back what met, so nothing",
                        "can fling a ship millions of blocks. Steps in free flight are never judged, whatever the speed.")
                .define("contactGovernor", true);
        CONTACT_GOVERNOR_MARGIN = b.comment(
                        "How much a ship's speed may still rise (m/s) in a contact step, and the energy of that rise: room for its",
                        "own thrust while it scrapes along or lifts off.")
                .defineInRange("contactGovernorMarginMps", 10.0, 0.0, 10000.0);
        MOVING_PISTONS_PASS_THROUGH = b.comment(
                        "A piston's head and the blocks it moves are, for the two ticks of their stroke, moving_piston blocks, and",
                        "Valkyrien Skies 2.4.11 takes those for full solid cubes: the moment a piston starts to extend, a whole block",
                        "appears inside the ship it pushes (or the wall a ship's piston pushes against) and VS flings the two apart.",
                        "On: moving pistons have no physics shape for their two ticks (ships go through them); the head and the",
                        "pushed blocks are ordinary blocks again when the stroke ends. Takes effect at the next game start.")
                .define("movingPistonsPassThrough", true);
        REDSTONE_BRIDGE = b.comment(
                        "Redstone between ships and the world, and between ships: for redstone, a ship block counts as if it stood",
                        "in the world cell its centre is in now (and a world block shows in the ship cell its centre is in), so a",
                        "ship carrying a redstone block lights the world's lamps, opens doors and fires pistons as it passes, a",
                        "lamp or piston on a ship turns on beside a world redstone block or lever, and two ships power each other.",
                        "Each turns off again when the ship moves on. Only empty cells pass a signal: a world block in a cell wins.")
                .define("redstoneBridge", true);
        REDSTONE_BRIDGE_HYSTERESIS = b.comment(
                        "How far (blocks) a ship block's centre must go past the face of the cell it counts in before it counts in",
                        "the next one: a ship resting on a cell boundary, or rocking on it, doesn't switch things on and off.")
                .defineInRange("redstoneBridgeHysteresis", 0.2, 0.0, 0.45);
        WEIGHTLESS_LIGHT_BLOCKS = b.comment(
                        "Light blocks (minecraft:light: the invisible debug light, and the lights Lively Lighting places, also on",
                        "ships) and structure voids are nothing to Valkyrien Skies 2.4.11's physics: no volume (VS took each for a",
                        "block of hull that displaces water, so lights under a ship's waterline lifted it out of the water) and no",
                        "mass (VS gives a block it has no mass for a ton). A waterlogged one is its water. Ships that already hold",
                        "such blocks have their mass worked out again once when they load. Off: Valkyrien Skies' own behaviour.",
                        "Takes effect at the next game start.")
                .define("weightlessLightBlocks", true);
        SHIPYARD_READS_DONT_LOAD = b.comment(
                        "Valkyrien Skies 2.4.11's checks between the world and nearby ships (fire spreading to a ship, lava,",
                        "explosions, ladders, mobs' paths) read the shipyard where a world position lands in a ship within a few",
                        "blocks. Where that's a shipyard chunk that isn't loaded (none of the ship's blocks in it, or a ship VS has",
                        "unloaded: past shipUnloadDistance, 196 blocks, while fire still ticks out to the simulation distance) each",
                        "check loaded the chunk on the server thread and waited for it, and the chunk unloaded again: a fire",
                        "burning beside such a ship stalled the server on every one of its ticks. On: such a read finds air",
                        "without loading anything. Off: Valkyrien Skies' own behaviour.")
                .define("shipyardReadsDontLoad", true);
        SHIPYARD_CHUNKS_GENERATE_ALONE = b.comment(
                        "Valkyrien Skies 2.4.11 keeps a ship's blocks in ordinary chunks far out in the world (the shipyard) and",
                        "loads each with the 24 empty chunks round it. Vanilla brings a chunk in by its neighbours out to 8",
                        "chunks, generated or read back from disk alike, so one ship chunk coming in pulled hundreds of chunks",
                        "with it. Several ships created or loaded at once (joining a world, flying up to a fleet) stalled the",
                        "server for seconds and could run the heap out. On: a shipyard chunk's terrain stages run alone, with no",
                        "neighbours, and those that only make terrain do nothing; its biomes, its light (lit with its eight",
                        "neighbours, as ever), saving and what it holds are unchanged. Off: Valkyrien Skies' own behaviour.",
                        "Read when a world starts.")
                .define("shipyardChunksGenerateAlone", true);
        SHIPYARD_CHUNKS_WITHOUT_HALO = b.comment(
                        "Round every ship chunk it loads, vanilla keeps a chunk holder for each chunk within 15 (about 1,150 for",
                        "a small ship): room for neighbours to be generated in, empty once shipyard chunks come in alone, and",
                        "walked every tick by vanilla's chunk ticking and by Valkyrien Skies' own search for newly loaded",
                        "chunks. On: in the shipyard only the 24 full chunks round a ship chunk and the ring of light-initialised",
                        "chunks those need are kept (about 100 holders for that small ship); a chunk that something asks for by",
                        "name gets its holder. Needs shipyardChunksGenerateAlone. Off: vanilla's halo. Read when a world starts.")
                .define("shipyardChunksWithoutHalo", true);
        SHIPS_SMOTHER_FIRE = b.comment(
                        "Ships put out fire: a fire block whose cell a solid block of a ship covers (a hull set down on burning",
                        "ground, or sliding through a fire) goes out, as placing a block there would. Off: ships pass through fire.")
                .define("shipsSmotherFire", true);
        SHIPS_CATCH_FIRE = b.comment(
                        "Experimental. Ships catch fire like entities: a ship whose flammable blocks (wood, wool...) touch fire or lava",
                        "burns for 8 seconds (15 after lava) after it last touched it, drawn with the entity flames, and while it",
                        "burns sets its own flammable blocks on real fire (with doFireTick on). It goes out mostly under water or in",
                        "the rain. Stone, metal and obsidian ships never catch. Off: ships never catch fire.")
                .define("shipsCatchFire", true);
        b.pop();
        b.comment("Thirst Was Taken").push("thirst");
        HAND_DRINKING = b.comment(
                        "Drinking mods' liquids straight from the world, the way Thirst Was Taken drinks water: crouch, empty hand",
                        "(both hands when Thirst Was Taken's own DrinkBothHandNeeded is on) and right-click the liquid. Which liquids",
                        "and what a mouthful does is up to the mod that adds them (Flow Fun!). Water is left to Thirst Was Taken,",
                        "whose own drinking by hand is its canDrinkByHand setting (off by default).")
                .define("handDrinking", true);
        HAND_DRINKING_WITHOUT_THIRST = b.comment("Allow drinking liquids by hand without Thirst Was Taken installed too (their effects only).")
                .define("handDrinkingWithoutThirst", false);
        HAND_DRINKING_COOLDOWN = b.comment("Ticks between two mouthfuls.")
                .defineInRange("handDrinkingCooldownTicks", 16, 1, 200);
        b.pop();
        b.comment("Liquids").push("liquids");
        FLUID_LOGGING = b.comment(
                        "Fluid-logging: a mod's liquids (Flow Fun!'s) fill waterloggable blocks (slabs, stairs, fences, walls, panes,",
                        "trapdoors, lanterns, Gravity Unbound's plating...) the way water does: a bucket of one on an empty block,",
                        "or its source spreading next to one; an empty bucket takes it back out. Gases, hot liquids (600 K and",
                        "up: vanilla never lava-logs either) and liquids their mod keeps out stay out. Off: no new block takes",
                        "another liquid (blocks already holding one keep it).")
                .define("fluidLogging", true);
        LIQUID_COATINGS = b.comment(
                        "Coats: a living thing (or a Valkyrien Skies ship) that has been in a liquid stays covered in it for a",
                        "while, the liquid's own short status effect. A fuel's coat catches from any flame near it and burns",
                        "longer, water (and rain) leaves it wet: its fire goes out and it doesn't catch until it has dried; other",
                        "coats hold an effect. Which liquids coat and how is up to the mod that adds them (Flow Fun!). A coat grows",
                        "with how deep and how long the body was in, runs down afterwards and is washed off by another liquid.",
                        "Off: nothing is coated (coats there are go at once).")
                .define("coatings", true);
        b.pop();
        b.comment("C2ME (Concurrent Chunk Management Engine)").push("c2me");
        C2ME_STORAGE_THREADS_ALWAYS_WAKE = b.comment(
                        "C2ME 0.2.0-alpha.13 reads and writes chunks on storage threads of its own, and wakes one only when its",
                        "queue looked empty before a request was added. When the thread empties the queue and falls asleep in",
                        "between, the request waits, and so does every chunk read after it, until something is written: chunks",
                        "that take a minute to load (C2ME logs 'Chunk read at pos ... took too long'), or a frozen game when",
                        "the server itself is waiting for the chunk. Loading many Valkyrien Skies ships at once (each in",
                        "regions of its own, read by several threads) made it likely. On: the thread is woken after every",
                        "request and sleeps a second at most. Off: C2ME's own behaviour. Only with that C2ME build.")
                .define("storageThreadsAlwaysWake", true);
        b.pop();
        SPEC = b.build();
    }

    /** Registers the file. Called once from the mod constructor. */
    public static void register(FMLJavaModLoadingContext context) {
        context.registerConfig(ModConfig.Type.COMMON, SPEC, FILE_NAME);
    }

    /** {@code valkyrienSkies.scaledShipFixes} (default true). @since 0.1.18 */
    public static boolean scaledShipFixes() {
        return ConfigUtil.getOr(SCALED_SHIP_FIXES, true);
    }

    /** {@code valkyrienSkies.contactGovernor} (default true). @since 0.1.18 */
    public static boolean contactGovernor() {
        return ConfigUtil.getOr(CONTACT_GOVERNOR, true);
    }

    /** {@code valkyrienSkies.contactGovernorMarginMps} (default 10). @since 0.1.18 */
    public static double contactGovernorMarginMps() {
        return ConfigUtil.getOr(CONTACT_GOVERNOR_MARGIN, 10.0);
    }

    /** {@code valkyrienSkies.movingPistonsPassThrough} (default true). @since 0.1.19 */
    public static boolean movingPistonsPassThrough() {
        return ConfigUtil.getOr(MOVING_PISTONS_PASS_THROUGH, true);
    }

    /** {@code valkyrienSkies.redstoneBridge} (default true). @since 0.1.20 */
    public static boolean redstoneBridge() {
        return ConfigUtil.getOr(REDSTONE_BRIDGE, true);
    }

    /** {@code valkyrienSkies.shipyardChunksGenerateAlone} (default true). @since 0.1.32 */
    public static boolean shipyardChunksGenerateAlone() {
        return ConfigUtil.getOr(SHIPYARD_CHUNKS_GENERATE_ALONE, true);
    }

    /** {@code valkyrienSkies.shipyardChunksWithoutHalo} (default true; only with shipyardChunksGenerateAlone). @since 0.1.32 */
    public static boolean shipyardChunksWithoutHalo() {
        return ConfigUtil.getOr(SHIPYARD_CHUNKS_WITHOUT_HALO, true);
    }

    /** {@code c2me.storageThreadsAlwaysWake} (default true). @since 0.1.32 */
    public static boolean c2meStorageThreadsAlwaysWake() {
        return ConfigUtil.getOr(C2ME_STORAGE_THREADS_ALWAYS_WAKE, true);
    }

    /** {@code valkyrienSkies.shipyardReadsDontLoad} (default true). @since 0.1.29 */
    public static boolean shipyardReadsDontLoad() {
        return ConfigUtil.getOr(SHIPYARD_READS_DONT_LOAD, true);
    }

    /** {@code valkyrienSkies.weightlessLightBlocks} (default true). @since 0.1.26 */
    public static boolean weightlessLightBlocks() {
        return ConfigUtil.getOr(WEIGHTLESS_LIGHT_BLOCKS, true);
    }

    /** {@code valkyrienSkies.shipsSmotherFire} (default true). @since 0.1.28 */
    public static boolean shipsSmotherFire() {
        return ConfigUtil.getOr(SHIPS_SMOTHER_FIRE, true);
    }

    /** {@code liquids.coatings} (default true). @since 0.1.33 */
    public static boolean liquidCoatings() {
        return ConfigUtil.getOr(LIQUID_COATINGS, true);
    }

    /** {@code valkyrienSkies.shipsCatchFire} (default true). @since 0.1.28 */
    public static boolean shipsCatchFire() {
        return ConfigUtil.getOr(SHIPS_CATCH_FIRE, true);
    }

    /** {@code valkyrienSkies.redstoneBridgeHysteresis} (default 0.2 blocks). @since 0.1.20 */
    public static double redstoneBridgeHysteresis() {
        return ConfigUtil.getOr(REDSTONE_BRIDGE_HYSTERESIS, 0.2);
    }

    /** {@code thirst.handDrinking} (default true). @since 0.1.21 */
    public static boolean handDrinking() {
        return ConfigUtil.getOr(HAND_DRINKING, true);
    }

    /** {@code thirst.handDrinkingWithoutThirst} (default false). @since 0.1.21 */
    public static boolean handDrinkingWithoutThirst() {
        return ConfigUtil.getOr(HAND_DRINKING_WITHOUT_THIRST, false);
    }

    /** {@code thirst.handDrinkingCooldownTicks} (default 16). @since 0.1.21 */
    public static int handDrinkingCooldownTicks() {
        return ConfigUtil.getOr(HAND_DRINKING_COOLDOWN, 16);
    }

    /** {@code liquids.fluidLogging} (default true). @since 0.1.22 */
    public static boolean fluidLogging() {
        return ConfigUtil.getOr(FLUID_LOGGING, true);
    }

    /** Whether ships follow Ad Astra's gravity ({@code valkyrienSkies.adAstraShipGravity}, default true). */
    public static boolean adAstraShipGravity() {
        return ConfigUtil.getOr(AD_ASTRA_SHIP_GRAVITY, true);
    }
}
