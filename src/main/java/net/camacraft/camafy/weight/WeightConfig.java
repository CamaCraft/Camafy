package net.camacraft.camafy.weight;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.electronwill.nightconfig.core.io.WritingMode;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.config.ConfigUtil;
import net.camacraft.camafy.config.IdMatcher;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The weight model's settings, in {@code config/camafy-weight.toml}. It is a COMMON config, not a
 * per-world SERVER one, because mass is read on both sides (Full Stop plays client-side sounds
 * scaled by it) and before any world is loaded.
 *
 * <p>Sections and keys keep WeightRS's names and paths from {@code weightrs-common.toml}, so a
 * tuned WeightRS file can be pasted over this one (Forge drops the keys that stayed in WeightRS)
 * or carried across with {@link #importLegacy}.
 *
 * <p>The raw values are parsed once into an immutable {@link Settings} snapshot that the per-tick
 * code reads, rebuilt when the file (re)loads and when tags change (tag entries are resolved per
 * entity type and item, and those answers go stale on {@code /reload}).
 *
 * <p>{@code configVersion} records which defaults a file was written with. When a file from an
 * older version is found, {@link #migrateOldDefaults} moves the settings still on an old default
 * to the new one before Forge reads the file (version 2, Camafy 0.1.4: carried items were far too
 * heavy, so block items are priced at a litre of their block instead of the whole block).
 */
public final class WeightConfig {
    private WeightConfig() {}

    static final ForgeConfigSpec SPEC;

    /** The defaults this build writes; see {@link #migrateOldDefaults}. */
    static final int CURRENT_VERSION = 2;

    // --- general ---
    private static final ForgeConfigSpec.IntValue CONFIG_VERSION;
    private static final ForgeConfigSpec.DoubleValue GLOBAL_MULTIPLIER;
    private static final ForgeConfigSpec.DoubleValue MAX_ENTITY_WEIGHT;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> ENTITY_BLACKLIST;

    // --- entities ---
    private static final ForgeConfigSpec.DoubleValue DEFAULT_DENSITY;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> ENTITY_WEIGHTS;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> ENTITY_DENSITIES;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> ENTITY_MULTIPLIERS;
    private static final ForgeConfigSpec.BooleanValue SCALE_OVERRIDES_BY_SIZE;
    private static final ForgeConfigSpec.DoubleValue MIN_SIZE_FACTOR;
    private static final ForgeConfigSpec.DoubleValue MAX_SIZE_FACTOR;

    // --- inventory ---
    private static final ForgeConfigSpec.BooleanValue ENABLE_INVENTORY_WEIGHT;
    private static final ForgeConfigSpec.BooleanValue INCLUDE_EQUIPMENT;
    private static final ForgeConfigSpec.BooleanValue INCLUDE_CONTAINER_ENTITIES;
    private static final ForgeConfigSpec.IntValue INVENTORY_SCAN_INTERVAL;
    private static final ForgeConfigSpec.DoubleValue CARRIED_WEIGHT_FRACTION;
    private static final ForgeConfigSpec.DoubleValue MAX_INVENTORY_WEIGHT;

    // --- items ---
    private static final ForgeConfigSpec.BooleanValue ENABLE_ITEM_WEIGHTS;
    private static final ForgeConfigSpec.BooleanValue USE_VS_BLOCK_MASS;
    private static final ForgeConfigSpec.DoubleValue ITEM_BLOCK_MASS_MULTIPLIER;
    private static final ForgeConfigSpec.DoubleValue DEFAULT_ITEM_WEIGHT;
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> ITEM_WEIGHTS;

    /** Every value in declaration order, and again by kind, for {@link #importLegacy}. */
    private static final List<ForgeConfigSpec.ConfigValue<?>> ALL = new ArrayList<>();
    private static final List<ForgeConfigSpec.ConfigValue<?>> SCALARS = new ArrayList<>();
    private static final List<ForgeConfigSpec.ConfigValue<List<? extends String>>> KEY_VALUE_LISTS = new ArrayList<>();
    private static final List<ForgeConfigSpec.ConfigValue<List<? extends String>>> ID_LISTS = new ArrayList<>();

    private static final String KEYS_HELP = "Keys can be an id (minecraft:cow), a tag (#minecraft:skeletons), a wildcard (somemod:*) or a /regex/;"
            + " an exact id beats a pattern, and among patterns the first listed wins.";

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.comment("General weight settings",
                "Shared by every mod that uses Camafy's weight system (Full Stop's ship weight and collisions).").push("general");
        // Not a SCALAR: never imported from an older file, only written with the defaults.
        CONFIG_VERSION = b.comment("Which Camafy defaults this file was written with. Leave it alone: when a newer Camafy",
                        "finds an older number here, it moves the settings still on an old default to the new one.")
                .defineInRange("configVersion", CURRENT_VERSION, 1, Integer.MAX_VALUE);
        ALL.add(CONFIG_VERSION);
        GLOBAL_MULTIPLIER = scalar(b.comment("Multiplier applied to every computed entity weight.")
                .defineInRange("globalWeightMultiplier", 1.0, 0.0, 1000.0));
        MAX_ENTITY_WEIGHT = scalar(b.comment("Hard cap (kg) on any single entity's total weight (including inventory).")
                .defineInRange("maxEntityWeightKg", 100000.0, 1.0, 1.0E9));
        ENTITY_BLACKLIST = idList(b.comment("Entities that never have weight, e.g. [\"minecraft:bat\", \"somemod:ghost\"].",
                        "Also takes tags (#minecraft:raiders), wildcards (somemod:*) and /regex/.")
                .defineListAllowEmpty("entityBlacklist", List.of(), WeightConfig::isValidIdEntry));
        b.pop();

        b.comment("Per-entity weight calculation",
                "Priority: API providers > entityWeights override > hitbox volume * density, then * entityMultipliers.",
                "Hitbox volume is taken in the standing pose, so crouching, swimming or gliding never makes anything lighter,",
                "and it follows size: babies, slimes and resized entities scale with it.",
                "All list entries use the form \"key=value\". " + KEYS_HELP).push("entities");
        DEFAULT_DENSITY = scalar(b.comment("Density (kg/m^3) used for entities with no override. Weight = hitbox volume * density.")
                .defineInRange("defaultDensityKgM3", 150.0, 0.0, 100000.0));
        ENTITY_WEIGHTS = keyValueList(b.comment("Absolute weight overrides in kg, at the entity's normal size: \"minecraft:iron_golem=3000\".")
                .defineListAllowEmpty("entityWeights", DefaultWeights.ENTITY_WEIGHTS, IdValueTable::isValidEntry));
        ENTITY_DENSITIES = keyValueList(b.comment("Density overrides in kg/m^3, useful for size-scaling mobs like slimes.")
                .defineListAllowEmpty("entityDensities", DefaultWeights.ENTITY_DENSITIES, IdValueTable::isValidEntry));
        ENTITY_MULTIPLIERS = keyValueList(b.comment("Multipliers applied to a specific entity's base weight: \"minecraft:cow=2.0\".")
                .defineListAllowEmpty("entityMultipliers", List.of(), IdValueTable::isValidEntry));
        SCALE_OVERRIDES_BY_SIZE = scalar(b.comment("Scale entityWeights overrides with the entity's size relative to its normal size (by volume, the cube law),",
                        "so a calf weighs an eighth of a cow and a big phantom more than a small one. Size mods count too:",
                        "a player shrunk to 1/16 with Pehkui weighs 1/4096 of 75 kg, one grown to 2 weighs 600 kg.",
                        "If false, an override is the same for every size. Weights from entityDensities / defaultDensityKgM3 are",
                        "hitbox volume * density, so they always follow size (that is how every slime size gets its weight).",
                        "What a resized entity carries is scaled the same way (a 1/16 player's inventory weighs 1/4096 as much).")
                .define("scaleOverridesBySize", true));
        MIN_SIZE_FACTOR = scalar(b.comment("Smallest size factor (volume relative to normal size) an override is scaled by.",
                        "1.0E-6 = a hundredth of the normal size each way; anything smaller weighs the same as that.")
                .defineInRange("minSizeFactor", 1.0E-6, 0.0, 1.0));
        MAX_SIZE_FACTOR = scalar(b.comment("Largest size factor an override is scaled by. 1.0E6 = a hundred times the normal size each way.",
                        "maxEntityWeightKg still caps the result.")
                .defineInRange("maxSizeFactor", 1.0E6, 1.0, 1.0E12));
        b.pop();

        b.comment("Inventory weight (items carried by entities)").push("inventory");
        ENABLE_INVENTORY_WEIGHT = scalar(b.comment("If false, carried items add no weight (hitbox-only mode).")
                .define("enableInventoryWeight", true));
        INCLUDE_EQUIPMENT = scalar(b.comment("Whether armor / held items on non-player mobs add weight.")
                .define("includeEquipment", true));
        INCLUDE_CONTAINER_ENTITIES = scalar(b.comment("Whether chest boats and chest/hopper minecarts add the weight of their contents.",
                        "Loot a container hasn't generated yet isn't counted.")
                .define("includeContainerEntities", true));
        INVENTORY_SCAN_INTERVAL = scalar(b.comment("Ticks between inventory re-scans (weight cache lifetime). Higher = cheaper.")
                .defineInRange("inventoryScanIntervalTicks", 20, 1, 1200));
        CARRIED_WEIGHT_FRACTION = scalar(b.comment("How much of the weight of what an entity carries (inventory, armour, held items, cargo)",
                        "counts toward its weight, e.g. what it presses on a ship's deck. 1.0 = in full (a carried item weighs",
                        "what it weighs on the ground), 0.5 = half, 0.0 = carried items weigh nothing.",
                        "To make items themselves lighter everywhere, lower itemBlockMassMultiplier or defaultItemWeightKg instead.")
                .defineInRange("carriedWeightFraction", 1.0, 0.0, 1.0));
        MAX_INVENTORY_WEIGHT = scalar(b.comment("Cap (kg) on how much carried weight counts for one entity, after carriedWeightFraction.",
                        "The default lets a player carry up to 2 tonnes (about 26 times a player's own 75 kg):",
                        "a full inventory of iron blocks reaches it, a stack of cobblestone (154 kg) is far below it.")
                .defineInRange("maxInventoryWeightKg", 2000.0, 0.0, 1.0E9));
        b.pop();

        b.comment("Item weights (dropped items and inventory contents)").push("items");
        ENABLE_ITEM_WEIGHTS = scalar(b.comment("Master switch for item weights. If false, items weigh nothing anywhere.")
                .define("enableItemWeights", true));
        USE_VS_BLOCK_MASS = scalar(b.comment("Price block items using the Valkyrien Skies block-mass system (when VS is installed),",
                        "so an item weighs the same as the block adds to a ship.")
                .define("useVsBlockMass", true));
        ITEM_BLOCK_MASS_MULTIPLIER = scalar(b.comment("A block item weighs its placed block's VS mass times this. A placed block is a cubic metre",
                        "(an oak log 800 kg, cobblestone 2400 kg, an iron block 7850 kg), far too heavy to carry by the stack,",
                        "so an item is one litre of its block by default (0.001): an oak log item 0.8 kg, cobblestone 2.4 kg,",
                        "an iron block 7.85 kg. 1.0 = an item weighs as much as the placed block. Applies to dropped items too.")
                .defineInRange("itemBlockMassMultiplier", 0.001, 0.0, 1000.0));
        DEFAULT_ITEM_WEIGHT = scalar(b.comment("Weight (kg) of a single item with no override and no block mass.")
                .defineInRange("defaultItemWeightKg", 0.5, 0.0, 100000.0));
        ITEM_WEIGHTS = keyValueList(b.comment("Per-item weight overrides in kg per single item: \"minecraft:iron_ingot=0.87\".",
                        "The defaults match the block-item price: nine ingots weigh one storage block item.",
                        "Overrides take priority over VS block mass. " + KEYS_HELP)
                .defineListAllowEmpty("itemWeights", DefaultWeights.ITEM_WEIGHTS, IdValueTable::isValidEntry));
        b.pop();

        SPEC = b.build();
    }

    private static <V extends ForgeConfigSpec.ConfigValue<?>> V scalar(V value) {
        ALL.add(value);
        SCALARS.add(value);
        return value;
    }

    private static ForgeConfigSpec.ConfigValue<List<? extends String>> keyValueList(ForgeConfigSpec.ConfigValue<List<? extends String>> value) {
        ALL.add(value);
        KEY_VALUE_LISTS.add(value);
        return value;
    }

    private static ForgeConfigSpec.ConfigValue<List<? extends String>> idList(ForgeConfigSpec.ConfigValue<List<? extends String>> value) {
        ALL.add(value);
        ID_LISTS.add(value);
        return value;
    }

    private static boolean isValidIdEntry(Object entry) {
        return entry instanceof String s && IdValueTable.isValidKey(s.trim());
    }

    // ------------------------------------------------------------------
    // Baked snapshot
    // ------------------------------------------------------------------

    /** What an entity type resolves to; NaN override means "use volume × density". */
    record EntityRule(boolean blacklisted, double overrideKg, double densityKgM3, double multiplier) {}

    /** Immutable, pre-parsed view of the config, plus per-type answers filled in as types are met. */
    static final class Settings {
        final double globalMultiplier;
        final double maxEntityWeightKg;
        final double defaultDensity;
        final boolean scaleOverridesBySize;
        final double minSizeFactor;
        final double maxSizeFactor;

        final boolean inventoryWeight;
        final boolean includeEquipment;
        final boolean includeContainerEntities;
        final int scanIntervalTicks;
        final double carriedWeightFraction;
        final double maxInventoryWeightKg;

        final boolean itemWeightsEnabled;
        final boolean useBlockMass;
        final double itemBlockMassMultiplier;
        final double defaultItemWeightKg;

        private final IdMatcher<EntityType<?>> blacklist;
        private final IdValueTable<EntityType<?>> entityWeights;
        private final IdValueTable<EntityType<?>> entityDensities;
        private final IdValueTable<EntityType<?>> entityMultipliers;
        private final IdValueTable<Item> itemWeights;

        private final Map<EntityType<?>, EntityRule> entityRules = new ConcurrentHashMap<>();
        private final Map<Item, Double> itemOverrides = new ConcurrentHashMap<>();

        @SuppressWarnings("deprecation") // Forge marks BuiltInRegistries; they still hold every modded entry
        private Settings() {
            globalMultiplier = ConfigUtil.getOr(GLOBAL_MULTIPLIER);
            maxEntityWeightKg = ConfigUtil.getOr(MAX_ENTITY_WEIGHT);
            blacklist = IdMatcher.entities("entityBlacklist", ConfigUtil.getOr(ENTITY_BLACKLIST));

            defaultDensity = ConfigUtil.getOr(DEFAULT_DENSITY);
            entityWeights = IdValueTable.parse(BuiltInRegistries.ENTITY_TYPE, "entityWeights", ConfigUtil.getOr(ENTITY_WEIGHTS));
            entityDensities = IdValueTable.parse(BuiltInRegistries.ENTITY_TYPE, "entityDensities", ConfigUtil.getOr(ENTITY_DENSITIES));
            entityMultipliers = IdValueTable.parse(BuiltInRegistries.ENTITY_TYPE, "entityMultipliers", ConfigUtil.getOr(ENTITY_MULTIPLIERS));
            scaleOverridesBySize = ConfigUtil.getOr(SCALE_OVERRIDES_BY_SIZE);
            minSizeFactor = ConfigUtil.getOr(MIN_SIZE_FACTOR);
            maxSizeFactor = Math.max(minSizeFactor, ConfigUtil.getOr(MAX_SIZE_FACTOR));

            inventoryWeight = ConfigUtil.getOr(ENABLE_INVENTORY_WEIGHT);
            includeEquipment = ConfigUtil.getOr(INCLUDE_EQUIPMENT);
            includeContainerEntities = ConfigUtil.getOr(INCLUDE_CONTAINER_ENTITIES);
            scanIntervalTicks = ConfigUtil.getOr(INVENTORY_SCAN_INTERVAL);
            carriedWeightFraction = ConfigUtil.getOr(CARRIED_WEIGHT_FRACTION);
            maxInventoryWeightKg = ConfigUtil.getOr(MAX_INVENTORY_WEIGHT);

            itemWeightsEnabled = ConfigUtil.getOr(ENABLE_ITEM_WEIGHTS);
            useBlockMass = ConfigUtil.getOr(USE_VS_BLOCK_MASS);
            itemBlockMassMultiplier = ConfigUtil.getOr(ITEM_BLOCK_MASS_MULTIPLIER);
            defaultItemWeightKg = ConfigUtil.getOr(DEFAULT_ITEM_WEIGHT);
            itemWeights = IdValueTable.parse(BuiltInRegistries.ITEM, "itemWeights", ConfigUtil.getOr(ITEM_WEIGHTS));
        }

        EntityRule entityRule(EntityType<?> type) {
            return entityRules.computeIfAbsent(type, this::resolve);
        }

        private EntityRule resolve(EntityType<?> type) {
            if (blacklist.matches(type)) return new EntityRule(true, 0.0, 0.0, 0.0);
            double density = entityDensities.get(type);
            double multiplier = entityMultipliers.get(type);
            return new EntityRule(false, entityWeights.get(type),
                    Double.isNaN(density) ? defaultDensity : density,
                    Double.isNaN(multiplier) ? 1.0 : multiplier);
        }

        /** The item's configured weight, or NaN when it has none. */
        double itemOverride(Item item) {
            return itemOverrides.computeIfAbsent(item, itemWeights::get);
        }
    }

    static final String FILE_NAME = "camafy-weight.toml";

    private static final Object LOCK = new Object();
    private static final Object IMPORT_LOCK = new Object();
    private static volatile Settings settings;

    /** The current snapshot; the defaults until the file has loaded. */
    static Settings settings() {
        Settings s = settings;
        if (s == null) {
            synchronized (LOCK) {
                s = settings;
                if (s == null) settings = s = new Settings();
            }
        }
        return s;
    }

    /** True once {@code camafy-weight.toml} has been read (before that, the defaults apply). */
    public static boolean isLoaded() {
        return SPEC.isLoaded();
    }

    private static void rebake() {
        synchronized (LOCK) {
            settings = new Settings();
        }
        MassCache.invalidateAll();
    }

    static void onLoad(ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() != SPEC) return;
        rebake();
        Camafy.LOGGER.debug("Camafy weight config loaded");
    }

    static void onReload(ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() != SPEC) return;
        rebake();
        Camafy.LOGGER.debug("Camafy weight config reloaded");
    }

    static void onTagsUpdated(TagsUpdatedEvent event) {
        rebake();
    }

    // ------------------------------------------------------------------
    // Moving stale defaults forward
    // ------------------------------------------------------------------

    /**
     * Brings a {@code camafy-weight.toml} written by an older Camafy up to {@link #CURRENT_VERSION}:
     * every setting still on a default that has since been retuned gets the new default. A value
     * anyone changed never equals the old default, so it is kept. Called from Camafy's mod
     * constructor, so the file is rewritten (in one write, for the reason given in
     * {@link #importLegacy}) before Forge reads it; a missing file needs nothing, Forge writes the
     * current defaults.
     *
     * <p>Version 2 (Camafy 0.1.4), because carried items were far too heavy (a few oak logs
     * outweighed a small ship): {@code itemBlockMassMultiplier} 1.0 to 0.001,
     * {@code maxInventoryWeightKg} 20000 to 2000, and the {@code itemWeights} entries still at their
     * old values ({@code minecraft:iron_ingot=4} ...) to the matching new ones.
     */
    static void migrateOldDefaults() {
        Path path = FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
        if (!Files.isRegularFile(path)) return;
        synchronized (IMPORT_LOCK) {
            try (CommentedFileConfig file = CommentedFileConfig.builder(path)
                    .preserveInsertionOrder().writingMode(WritingMode.REPLACE).build()) {
                file.load();
                // Files from before version 2 have no configVersion at all.
                int version = file.get(CONFIG_VERSION.getPath()) instanceof Number n ? n.intValue() : 1;
                if (version >= CURRENT_VERSION) return;
                List<String> moved = new ArrayList<>();
                if (version < 2) {
                    moveScalar(file, ITEM_BLOCK_MASS_MULTIPLIER, V1_ITEM_BLOCK_MASS_MULTIPLIER, moved);
                    moveScalar(file, MAX_INVENTORY_WEIGHT, V1_MAX_INVENTORY_WEIGHT, moved);
                    moveEntries(file, ITEM_WEIGHTS, DefaultWeights.ITEM_WEIGHTS_V1, DefaultWeights.ITEM_WEIGHTS, moved);
                }
                file.set(CONFIG_VERSION.getPath(), CURRENT_VERSION);
                file.save();
                if (moved.isEmpty()) {
                    Camafy.LOGGER.info("{} updated to config version {}; no setting was still on a retuned default",
                            FILE_NAME, CURRENT_VERSION);
                } else {
                    Camafy.LOGGER.info("{} updated to config version {}; moved to the new defaults: {}",
                            FILE_NAME, CURRENT_VERSION, String.join("; ", moved));
                }
            } catch (RuntimeException e) {
                Camafy.LOGGER.warn("Couldn't move {} to the new weight defaults: {}", FILE_NAME, e.toString());
            }
        }
    }

    /** Defaults before config version 2 (Camafy 0.1.0 to 0.1.3, and WeightRS before that). */
    private static final double V1_ITEM_BLOCK_MASS_MULTIPLIER = 1.0;
    private static final double V1_MAX_INVENTORY_WEIGHT = 20000.0;

    private static void moveScalar(Config file, ForgeConfigSpec.ConfigValue<?> value, double oldDefault, List<String> moved) {
        if (file.get(value.getPath()) instanceof Number n && isSame(n.doubleValue(), oldDefault)) {
            file.set(value.getPath(), value.getDefault());
            moved.add(String.join(".", value.getPath()) + " " + oldDefault + " -> " + value.getDefault());
        }
    }

    /** Replaces the entries still exactly at an old default with the new entry for the same key. */
    private static void moveEntries(Config file, ForgeConfigSpec.ConfigValue<List<? extends String>> value,
                                    List<String> oldDefaults, List<String> newDefaults, List<String> moved) {
        List<String> current = strings(file.get(value.getPath()));
        if (current == null) return;
        Map<String, String> newByKey = new LinkedHashMap<>();
        for (String entry : newDefaults) newByKey.put(IdValueTable.keyOf(entry), entry);
        List<String> out = new ArrayList<>(current.size());
        int count = 0;
        for (String entry : current) {
            String replacement = isOldDefaultEntry(entry, oldDefaults) ? newByKey.get(IdValueTable.keyOf(entry)) : null;
            if (replacement != null && !replacement.equals(entry)) {
                out.add(replacement);
                count++;
            } else {
                out.add(entry);
            }
        }
        if (count > 0) {
            file.set(value.getPath(), out);
            moved.add(String.join(".", value.getPath()) + ": " + count + " entries");
        }
    }

    private static boolean isOldDefaultEntry(String entry, List<String> oldDefaults) {
        String compact = entry.replace(" ", "");
        for (String old : oldDefaults) {
            if (old.equals(compact)) return true;
        }
        return false;
    }

    /**
     * Whether an imported value is only the default of an older version, i.e. not a choice anyone
     * made: importing it would undo the retune ({@link #migrateOldDefaults}).
     */
    private static boolean isStaleDefault(ForgeConfigSpec.ConfigValue<?> value, Object candidate) {
        if (!(candidate instanceof Number n)) return false;
        if (value == ITEM_BLOCK_MASS_MULTIPLIER) return isSame(n.doubleValue(), V1_ITEM_BLOCK_MASS_MULTIPLIER);
        if (value == MAX_INVENTORY_WEIGHT) return isSame(n.doubleValue(), V1_MAX_INVENTORY_WEIGHT);
        return false;
    }

    private static boolean isSame(double a, double b) {
        return Math.abs(a - b) <= 1.0E-9 * Math.max(1.0, Math.abs(b));
    }

    // ------------------------------------------------------------------
    // Importing an older config
    // ------------------------------------------------------------------

    /**
     * Carries values over from a config laid out like this one: WeightRS's old
     * {@code weightrs-common.toml}, read as a plain file before WeightRS's own spec strips the keys
     * that moved here. Call it from a mod constructor: the values are then written into
     * {@code camafy-weight.toml} before Forge reads it, and apply from the first tick. Called later,
     * the file is still updated, and takes effect when Forge's file watcher reloads it (moments later).
     *
     * <p>It edits the file on disk in one write rather than setting the loaded values: Forge
     * autosaves after every single {@code set} while its watcher reloads the file on another thread,
     * so a run of sets can be undone halfway through.
     *
     * <p>Nothing already tuned here is overwritten:
     * <ul>
     *   <li>a single value is copied only while this file still has its default;</li>
     *   <li>{@code key=value} lists are merged: keys missing here are appended, and a key present
     *   in both takes the imported value only while this list is still at its default;</li>
     *   <li>the blacklist gets the union of both.</li>
     * </ul>
     * Keys this config doesn't have (WeightRS's physics settings), invalid values, and values that
     * are only an older version's default (WeightRS's full-block item prices, see
     * {@link #migrateOldDefaults}) are ignored.
     *
     * @param legacy the old file's contents
     * @param source a name for the log, e.g. {@code "weightrs-common.toml"}
     * @return how many settings were changed
     */
    public static int importLegacy(UnmodifiableConfig legacy, String source) {
        Objects.requireNonNull(legacy, "legacy");
        Path path = FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
        synchronized (IMPORT_LOCK) {
            try (CommentedFileConfig file = CommentedFileConfig.builder(path)
                    .preserveInsertionOrder().writingMode(WritingMode.REPLACE).build()) {
                if (Files.exists(path)) {
                    file.load();
                } else {
                    // A new file gets every default first, so its sections come out in the usual
                    // order; Forge adds the comments when it loads it.
                    for (ForgeConfigSpec.ConfigValue<?> value : ALL) file.set(value.getPath(), value.getDefault());
                }
                int changed = merge(file, legacy);
                if (changed > 0) {
                    file.save();
                    Camafy.LOGGER.info("Imported {} weight setting(s) from {} into {}", changed, source, FILE_NAME);
                }
                return changed;
            } catch (RuntimeException e) {
                Camafy.LOGGER.warn("Couldn't import weight settings from {}: {}", source, e.toString());
                return 0;
            }
        }
    }

    private static int merge(Config file, UnmodifiableConfig legacy) {
        int changed = 0;
        for (ForgeConfigSpec.ConfigValue<?> value : SCALARS) {
            Object current = convert(file.get(value.getPath()), value.getDefault());
            if (current != null && !current.equals(value.getDefault())) continue;
            Object candidate = convert(legacy.get(value.getPath()), value.getDefault());
            if (candidate != null && !candidate.equals(value.getDefault()) && !isStaleDefault(value, candidate)
                    && trySet(file, value, candidate)) changed++;
        }
        for (ForgeConfigSpec.ConfigValue<List<? extends String>> value : KEY_VALUE_LISTS) {
            List<String> old = strings(legacy.get(value.getPath()));
            if (old == null) continue;
            // WeightRS's own defaults (iron_ingot=4 ...) are the retuned version-1 ones: not a choice.
            if (value == ITEM_WEIGHTS) old.removeIf(entry -> isOldDefaultEntry(entry, DefaultWeights.ITEM_WEIGHTS_V1));
            List<String> current = currentList(file, value);
            if (trySet(file, value, mergeKeyValues(current, old, current.equals(value.getDefault())))) changed++;
        }
        for (ForgeConfigSpec.ConfigValue<List<? extends String>> value : ID_LISTS) {
            List<String> old = strings(legacy.get(value.getPath()));
            if (old == null) continue;
            LinkedHashSet<String> union = new LinkedHashSet<>(currentList(file, value));
            union.addAll(old);
            if (trySet(file, value, List.copyOf(union))) changed++;
        }
        return changed;
    }

    private static List<String> currentList(Config file, ForgeConfigSpec.ConfigValue<List<? extends String>> value) {
        List<String> current = strings(file.get(value.getPath()));
        return current != null ? current : List.copyOf(value.getDefault());
    }

    /** Writes {@code candidate} if the spec accepts it and it differs from what the file has. */
    private static boolean trySet(Config file, ForgeConfigSpec.ConfigValue<?> value, Object candidate) {
        Object spec = SPEC.getSpec().get(value.getPath());
        if (!(spec instanceof ForgeConfigSpec.ValueSpec valueSpec) || !valueSpec.test(candidate)) return false;
        Object current = file.get(value.getPath());
        if (candidate.equals(current instanceof List<?> ? strings(current) : convert(current, value.getDefault()))) return false;
        file.set(value.getPath(), candidate);
        return true;
    }

    /** TOML hands back whatever number type the file used; match the value's own type. */
    private static Object convert(Object old, Object template) {
        if (old == null) return null;
        if (template instanceof Double) return old instanceof Number n ? n.doubleValue() : null;
        if (template instanceof Integer) return old instanceof Number n ? n.intValue() : null;
        if (template instanceof Boolean) return old instanceof Boolean ? old : null;
        return null;
    }

    private static List<String> strings(Object old) {
        if (!(old instanceof List<?> list)) return null;
        List<String> out = new ArrayList<>();
        for (Object o : list) {
            if (o instanceof String s) out.add(s);
        }
        return out;
    }

    private static List<String> mergeKeyValues(List<? extends String> current, List<String> old, boolean oldWins) {
        Map<String, String> byKey = new LinkedHashMap<>();
        for (String entry : current) {
            String key = IdValueTable.keyOf(entry);
            byKey.put(key == null ? entry : key, entry);
        }
        for (String entry : old) {
            if (!IdValueTable.isValidEntry(entry)) continue;
            String key = IdValueTable.keyOf(entry);
            if (oldWins || !byKey.containsKey(key)) byKey.put(key, entry);
        }
        return List.copyOf(byKey.values());
    }
}
