package net.camacraft.camafy.liquid;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Everything a liquid is, described the same way for every liquid, water being the baseline. A
 * liquid mod (Flow Fun!) builds one of these per liquid and registers it with {@link Liquids}; any
 * mod can then ask what the liquid at a position does (how dense it is, whether it burns, what it
 * does to a mob) without knowing the mod that added it. Vanilla water and lava have entries too.
 *
 * <p>Immutable; build one with {@link #builder(ResourceLocation)}. Dist-neutral (no client
 * classes): the build's isolation check enforces it, because servers answer these questions.
 *
 * <p>The numbers are in Forge's units where Forge has them, so a {@code FluidType} can be built
 * straight from a description: density in kg/m3 (water 1000, lava 3100), viscosity (water 1000,
 * lava 6000), temperature in kelvin (water 300, lava 1300). Flow speed is relative to water
 * (1 = water's 5-tick spread delay; 2 = twice as fast). Spread distance is the farthest a flowing
 * block gets from its source on flat ground (water 7); the game's eight flow levels allow 7, 3, 2
 * and 1, and {@link #dropOff()} picks the nearest.
 *
 * @since 0.1.17
 */
public final class LiquidProperties {

    /** How a liquid burns. */
    public enum Flammability { NONE, FLAMMABLE, EXPLOSIVE }

    /** What being submerged does to the air. */
    public enum Breathability { DROWNS, SUFFOCATES, BREATHABLE }

    /** What makes a source block vanish over time. */
    public enum EvaporationTrigger { NONE, SUN, OPEN_SKY, HEAT, SUN_OR_HEAT, NETHER, ALWAYS }

    /** What a rule does to an entity the liquid names. */
    public enum EntityRuleKind { BONUS_DAMAGE, HEAL, IMMUNE }

    /** What a liquid does to an item dropped into it. */
    public enum ItemAction { TRANSFORM, DESTROY, CLEAN, FLOAT }

    /** Evaporation: the trigger and the chance per random tick of a source block (0..1). */
    public record Evaporation(EvaporationTrigger trigger, double chancePerRandomTick) {
        public static final Evaporation NONE = new Evaporation(EvaporationTrigger.NONE, 0.0);
        public boolean evaporates() { return trigger != EvaporationTrigger.NONE && chancePerRandomTick > 0.0; }
    }

    /**
     * Fire. {@code flammability} and {@code fireSpreadSpeed} are vanilla's block numbers (planks:
     * 20 and 5; a thin fuel: 60 and 30). {@code explosionPower} is TNT's 4.0 scale, for EXPLOSIVE
     * liquids. {@code flashFire}: fire set to one block of a pool races across the whole connected
     * pool (capped at {@code maxPoolBlocks}).
     */
    public record Fire(Flammability kind, int flammability, int fireSpreadSpeed, float explosionPower,
                       int maxPoolBlocks, boolean flashFire) {
        public static final Fire NONE = new Fire(Flammability.NONE, 0, 0, 0.0F, 0, false);
        public static Fire flammable(int flammability, int spreadSpeed, boolean flashFire) {
            return new Fire(Flammability.FLAMMABLE, flammability, spreadSpeed, 0.0F, 256, flashFire);
        }
        public static Fire explosive(float power, int maxPoolBlocks) {
            return new Fire(Flammability.EXPLOSIVE, 60, 30, power, maxPoolBlocks, false);
        }
        public boolean burns() { return kind != Flammability.NONE; }
    }

    /** A status effect to apply: its registry id, amplifier (0 = level I) and duration in ticks. */
    public record EffectSpec(ResourceLocation effect, int amplifier, int durationTicks) {
        public EffectSpec(String effect, int amplifier, int durationTicks) {
            this(ResourceLocation.parse(effect), amplifier, durationTicks);
        }
    }

    /**
     * What touching the liquid does, applied to living entities inside it. {@code damage} is dealt
     * every {@code damageIntervalTicks} with the damage type {@code damageType} (null: the generic
     * one the liquid mod chooses). {@code fireSeconds} sets the entity on fire; {@code
     * freezeTicksPerTick} adds powder-snow freezing each tick.
     */
    public record Contact(List<EffectSpec> effects, float damage, int damageIntervalTicks,
                          @Nullable ResourceLocation damageType, int fireSeconds, int freezeTicksPerTick) {
        public static final Contact NONE = new Contact(List.of(), 0.0F, 20, null, 0, 0);
        public Contact {
            effects = List.copyOf(effects);
        }
        public boolean doesAnything() {
            return !effects.isEmpty() || damage > 0.0F || fireSeconds > 0 || freezeTicksPerTick > 0;
        }
    }

    /**
     * Fumes: effects on entities within {@code radius} blocks of the liquid without touching it.
     * {@code suffocateAfterTicks} > 0: an entity exposed continuously for that long starts losing
     * air as if drowning.
     */
    public record Fumes(int radius, List<EffectSpec> effects, int suffocateAfterTicks) {
        public static final Fumes NONE = new Fumes(0, List.of(), 0);
        public Fumes {
            effects = List.copyOf(effects);
        }
        public boolean any() { return radius > 0 && (!effects.isEmpty() || suffocateAfterTicks > 0); }
    }

    /** Underwater view: fog colour (RGB) and density 0..1 (water about 0.1, opaque muck 0.9). */
    public record Fog(int color, float density) {
        public static final Fog WATER = new Fog(0x3F76E4, 0.12F);
    }

    /**
     * What the liquid leaves on a body that has been in it: a coat, the liquid's own short "status effect" (see
     * {@code liquid.coating.Coatings}). {@code durationTicks} is how long a full coat lasts once the body is out
     * (0: the liquid coats nothing); a body gets a full coat after about two seconds fully submerged, less for a
     * dip. {@code flammability} (0..100, vanilla's block scale: planks 20, a thin fuel 60) makes the coated body
     * catch from fire near it, the further off the higher, and burn until the coat has burned away. {@code wet}:
     * the coat puts the body's fire out and keeps it from catching, drying a little each time. {@code effects}
     * are held on a coated living entity for as long as the coat lasts.
     *
     * @since 0.1.33
     */
    public record Coat(int durationTicks, int flammability, boolean wet, List<EffectSpec> effects) {
        public static final Coat NONE = new Coat(0, 0, false, List.of());
        public Coat {
            durationTicks = Math.max(0, durationTicks);
            flammability = Math.max(0, Math.min(100, flammability));
            effects = List.copyOf(effects);
        }
        /** A coat that only wets (water's). */
        public static Coat wet(int durationTicks) { return new Coat(durationTicks, 0, true, List.of()); }
        /** A coat that burns. */
        public static Coat flammable(int durationTicks, int flammability) { return new Coat(durationTicks, flammability, false, List.of()); }
        /** A coat that only holds effects. */
        public static Coat effects(int durationTicks, EffectSpec... effects) { return new Coat(durationTicks, 0, false, List.of(effects)); }
        /** This coat with these effects held as well. */
        public Coat with(EffectSpec... more) {
            List<EffectSpec> all = new ArrayList<>(effects);
            all.addAll(List.of(more));
            return new Coat(durationTicks, flammability, wet, all);
        }
        public boolean coats() { return durationTicks > 0; }
        public boolean burns() { return flammability > 0; }
    }

    /**
     * An entity rule: {@code matcher} is an entity type id ({@code minecraft:slime}) or an entity
     * type tag ({@code #minecraft:undead}); {@code amount} is bonus damage per contact hit or
     * healing per hit (unused for IMMUNE).
     */
    public record EntityRule(String matcher, EntityRuleKind kind, float amount) {
        public boolean matches(Entity entity) {
            return Matchers.matchesEntity(matcher, entity);
        }
    }

    /**
     * A block rule: blocks matching {@code from} (an id or a {@code #tag}) next to the liquid
     * become {@code to} (null: air, the block dissolves) with {@code chance} per random tick.
     * {@code onContact}: also applied at once, when the liquid arrives next to the block.
     */
    public record BlockRule(String from, @Nullable ResourceLocation to, double chance, boolean onContact) {
        public boolean matches(BlockState state) {
            return Matchers.matchesBlock(from, state);
        }
    }

    /**
     * An item rule: items matching {@code from} (an id or a {@code #tag}) dropped in are
     * transformed into {@code to}, destroyed, cleaned (dye and the like stripped; the liquid mod
     * decides what cleaning means) or kept afloat.
     */
    public record ItemRule(String from, ItemAction action, @Nullable ResourceLocation to) {
        public boolean matches(ItemStack stack) {
            return Matchers.matchesItem(from, stack);
        }
    }

    private final ResourceLocation id;
    private final String descriptionId;
    private final String family;
    private final int tint;
    private final double flowSpeed;
    private final int spreadDistance;
    private final int slopeFindDistance;
    private final boolean infiniteSource;
    private final int density;
    private final int viscosity;
    private final int temperature;
    private final int lightLevel;
    private final Evaporation evaporation;
    private final Fire fire;
    private final boolean conductive;
    private final Fog fog;
    private final Breathability breathability;
    private final Fumes fumes;
    private final Contact contact;
    private final List<EntityRule> entityRules;
    private final List<BlockRule> blockRules;
    private final List<ItemRule> itemRules;
    private final double gravityResponse;
    private final boolean antiGravity;
    @Nullable private final TagKey<Item> containers;
    private final boolean waterLike;
    private final boolean swimmable;
    private final boolean boatable;
    private final boolean pushesEntities;
    private final float fallDistanceModifier;
    private final float explosionResistance;
    private final double solidAboveMps;
    private final Coat coat;

    private LiquidProperties(Builder b) {
        this.id = b.id;
        this.descriptionId = b.descriptionId != null ? b.descriptionId : "liquid." + b.id.getNamespace() + "." + b.id.getPath();
        this.family = b.family;
        this.tint = b.tint;
        this.flowSpeed = b.flowSpeed;
        this.spreadDistance = b.spreadDistance;
        this.slopeFindDistance = b.slopeFindDistance;
        this.infiniteSource = b.infiniteSource;
        this.density = b.density;
        this.viscosity = b.viscosity;
        this.temperature = b.temperature;
        this.lightLevel = b.lightLevel;
        this.evaporation = b.evaporation;
        this.fire = b.fire;
        this.conductive = b.conductive;
        this.fog = b.fog;
        this.breathability = b.breathability;
        this.fumes = b.fumes;
        this.contact = b.contact;
        this.entityRules = List.copyOf(b.entityRules);
        this.blockRules = List.copyOf(b.blockRules);
        this.itemRules = List.copyOf(b.itemRules);
        this.gravityResponse = b.gravityResponse;
        this.antiGravity = b.antiGravity;
        this.containers = b.containers;
        this.waterLike = b.waterLike;
        this.swimmable = b.swimmable;
        this.boatable = b.boatable;
        this.pushesEntities = b.pushesEntities;
        this.fallDistanceModifier = b.fallDistanceModifier;
        this.explosionResistance = b.explosionResistance;
        this.solidAboveMps = b.solidAboveMps;
        this.coat = b.coat;
    }

    public static Builder builder(ResourceLocation id) {
        return new Builder(id);
    }

    /** A builder starting from this liquid's values (for a variant: diluted honey from honey). */
    public Builder toBuilder(ResourceLocation newId) {
        Builder b = new Builder(newId);
        b.descriptionId = null;
        b.family = family; b.tint = tint; b.flowSpeed = flowSpeed; b.spreadDistance = spreadDistance;
        b.slopeFindDistance = slopeFindDistance; b.infiniteSource = infiniteSource; b.density = density;
        b.viscosity = viscosity; b.temperature = temperature; b.lightLevel = lightLevel; b.evaporation = evaporation;
        b.fire = fire; b.conductive = conductive; b.fog = fog; b.breathability = breathability; b.fumes = fumes;
        b.contact = contact; b.entityRules.addAll(entityRules); b.blockRules.addAll(blockRules);
        b.itemRules.addAll(itemRules); b.gravityResponse = gravityResponse; b.antiGravity = antiGravity;
        b.containers = containers; b.waterLike = waterLike; b.swimmable = swimmable; b.boatable = boatable;
        b.pushesEntities = pushesEntities; b.fallDistanceModifier = fallDistanceModifier;
        b.explosionResistance = explosionResistance;
        b.solidAboveMps = solidAboveMps;
        b.coat = coat;
        return b;
    }

    // ---- identity ----

    public ResourceLocation id() { return id; }
    /** The translation key of the liquid's name. */
    public String descriptionId() { return descriptionId; }
    /** The liquid mod's grouping ("solvents", "fuels", ...); free text, "" for vanilla. */
    public String family() { return family; }
    /** ARGB tint over the liquid's textures. */
    public int tint() { return tint; }

    // ---- flow ----

    public double flowSpeed() { return flowSpeed; }
    public int spreadDistance() { return spreadDistance; }
    public int slopeFindDistance() { return slopeFindDistance; }
    public boolean infiniteSource() { return infiniteSource; }
    /** Ticks between spread steps: water's 5 divided by the flow speed, 1..60. */
    public int tickDelay() {
        return (int) Math.max(1, Math.min(60, Math.round(5.0 / Math.max(0.05, flowSpeed))));
    }
    /** The flow level lost per block, from the spread distance (7 -> 1, 3 -> 2, 2 -> 3, 1 -> 4). */
    public int dropOff() {
        if (spreadDistance >= 5) return 1;
        if (spreadDistance >= 3) return 2;
        if (spreadDistance == 2) return 3;
        return 4;
    }

    // ---- physics ----

    public int density() { return density; }
    public int viscosity() { return viscosity; }
    public int temperature() { return temperature; }
    public int lightLevel() { return lightLevel; }
    /** Hot enough to set things alight and melt ice (600 K and up). */
    public boolean isHot() { return temperature >= 600; }
    /** Cold enough to freeze water and mobs (200 K and below). */
    public boolean isCold() { return temperature <= 200; }
    public double gravityResponse() { return gravityResponse; }
    /** Treats the local down as up: pools on ceilings. */
    public boolean antiGravity() { return antiGravity; }
    public float fallDistanceModifier() { return fallDistanceModifier; }
    public float explosionResistance() { return explosionResistance; }
    /**
     * The speed (m/s, into the liquid) at and above which the liquid acts as a solid block, as a
     * shear-thickening liquid does (Flow Fun's oobleck): a body moving into it that fast is stopped at
     * its surface like by a block, and a mod judging impacts treats the hit as one on a block. 0 (the
     * default) means never. See {@link Liquids#actsSolid}.
     *
     * @since 0.1.20
     */
    public double solidAboveMps() { return solidAboveMps; }
    /** What the liquid leaves on a body that has been in it ({@link Coat#NONE}: nothing). @since 0.1.33 */
    public Coat coat() { return coat; }

    // ---- behaviour ----

    public Evaporation evaporation() { return evaporation; }
    public Fire fire() { return fire; }
    public boolean conductive() { return conductive; }
    public Fog fog() { return fog; }
    public Breathability breathability() { return breathability; }
    public Fumes fumes() { return fumes; }
    public Contact contact() { return contact; }
    public List<EntityRule> entityRules() { return entityRules; }
    public List<BlockRule> blockRules() { return blockRules; }
    public List<ItemRule> itemRules() { return itemRules; }
    /** Items that may hold the liquid; null means any container. */
    @Nullable public TagKey<Item> containers() { return containers; }
    /** Counts as water for the world: hydrates farmland, puts out fire, sets concrete. */
    public boolean waterLike() { return waterLike; }
    public boolean swimmable() { return swimmable; }
    public boolean boatable() { return boatable; }
    public boolean pushesEntities() { return pushesEntities; }

    /** Whether a source block needs random ticks (evaporation, block rules, heat or cold). */
    public boolean needsRandomTicks() {
        return evaporation.evaporates() || !blockRules.isEmpty() || isHot() || isCold();
    }

    /** Whether the liquid's container rules allow this item to hold it. */
    public boolean mayBeHeldBy(ItemStack container) {
        return containers == null || container.is(containers);
    }

    /** The first entity rule matching the entity, or null. */
    @Nullable
    public EntityRule entityRule(Entity entity) {
        for (EntityRule rule : entityRules) if (rule.matches(entity)) return rule;
        return null;
    }

    @Override
    public String toString() {
        return "LiquidProperties[" + id + "]";
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof LiquidProperties other && other.id.equals(id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    /** The builder; every value starts at water's. */
    public static final class Builder {
        private final ResourceLocation id;
        @Nullable private String descriptionId;
        private String family = "";
        private int tint = 0xFF3F76E4;
        private double flowSpeed = 1.0;
        private int spreadDistance = 7;
        private int slopeFindDistance = 4;
        private boolean infiniteSource = true;
        private int density = 1000;
        private int viscosity = 1000;
        private int temperature = 300;
        private int lightLevel = 0;
        private Evaporation evaporation = Evaporation.NONE;
        private Fire fire = Fire.NONE;
        private boolean conductive = false;
        private Fog fog = Fog.WATER;
        private Breathability breathability = Breathability.DROWNS;
        private Fumes fumes = Fumes.NONE;
        private Contact contact = Contact.NONE;
        private final List<EntityRule> entityRules = new ArrayList<>();
        private final List<BlockRule> blockRules = new ArrayList<>();
        private final List<ItemRule> itemRules = new ArrayList<>();
        private double gravityResponse = 1.0;
        private boolean antiGravity = false;
        @Nullable private TagKey<Item> containers = null;
        private boolean waterLike = false;
        private boolean swimmable = true;
        private boolean boatable = false;
        private boolean pushesEntities = true;
        private float fallDistanceModifier = 0.0F;
        private float explosionResistance = 100.0F;
        private double solidAboveMps = 0.0;
        private Coat coat = Coat.NONE;

        private Builder(ResourceLocation id) {
            this.id = Objects.requireNonNull(id, "id");
        }

        public Builder descriptionId(String key) { this.descriptionId = key; return this; }
        public Builder family(String family) { this.family = family == null ? "" : family.toLowerCase(Locale.ROOT); return this; }
        public Builder tint(int argb) { this.tint = argb; return this; }
        /** Relative to water: 2 = twice as fast, 0.5 = half. */
        public Builder flowSpeed(double relative) { this.flowSpeed = relative; return this; }
        /** Blocks from the source on flat ground, 1..7 (water 7). */
        public Builder spreadDistance(int blocks) { this.spreadDistance = Math.max(1, Math.min(7, blocks)); return this; }
        /** How far a flow looks for a drop to run toward (water 4; thin liquids 5 or 6). */
        public Builder slopeFindDistance(int blocks) { this.slopeFindDistance = Math.max(1, Math.min(8, blocks)); return this; }
        public Builder infiniteSource(boolean v) { this.infiniteSource = v; return this; }
        public Builder density(int kgPerM3) { this.density = kgPerM3; return this; }
        public Builder viscosity(int v) { this.viscosity = Math.max(1, v); return this; }
        public Builder temperature(int kelvin) { this.temperature = kelvin; return this; }
        public Builder lightLevel(int level) { this.lightLevel = Math.max(0, Math.min(15, level)); return this; }
        public Builder evaporation(EvaporationTrigger trigger, double chancePerRandomTick) { this.evaporation = new Evaporation(trigger, chancePerRandomTick); return this; }
        public Builder fire(Fire fire) { this.fire = fire; return this; }
        public Builder conductive(boolean v) { this.conductive = v; return this; }
        public Builder fog(int rgb, float density) { this.fog = new Fog(rgb & 0xFFFFFF, Math.max(0.0F, Math.min(1.0F, density))); return this; }
        public Builder breathability(Breathability b) { this.breathability = b; return this; }
        public Builder fumes(int radius, int suffocateAfterTicks, EffectSpec... effects) { this.fumes = new Fumes(radius, List.of(effects), suffocateAfterTicks); return this; }
        public Builder contact(Contact contact) { this.contact = contact; return this; }
        /** Status effects on contact; combine with {@link #contactDamage}. */
        public Builder contactEffects(EffectSpec... effects) {
            this.contact = new Contact(List.of(effects), contact.damage(), contact.damageIntervalTicks(), contact.damageType(), contact.fireSeconds(), contact.freezeTicksPerTick());
            return this;
        }
        public Builder contactDamage(float damage, int intervalTicks, @Nullable ResourceLocation damageType) {
            this.contact = new Contact(contact.effects(), damage, Math.max(1, intervalTicks), damageType, contact.fireSeconds(), contact.freezeTicksPerTick());
            return this;
        }
        public Builder contactFire(int seconds) {
            this.contact = new Contact(contact.effects(), contact.damage(), contact.damageIntervalTicks(), contact.damageType(), seconds, contact.freezeTicksPerTick());
            return this;
        }
        public Builder contactFreeze(int ticksPerTick) {
            this.contact = new Contact(contact.effects(), contact.damage(), contact.damageIntervalTicks(), contact.damageType(), contact.fireSeconds(), ticksPerTick);
            return this;
        }
        public Builder entityRule(String matcher, EntityRuleKind kind, float amount) { this.entityRules.add(new EntityRule(matcher, kind, amount)); return this; }
        public Builder blockRule(String from, @Nullable ResourceLocation to, double chance, boolean onContact) { this.blockRules.add(new BlockRule(from, to, chance, onContact)); return this; }
        /** The block dissolves to air. */
        public Builder dissolves(String from, double chance) { return blockRule(from, null, chance, false); }
        public Builder itemRule(String from, ItemAction action, @Nullable ResourceLocation to) { this.itemRules.add(new ItemRule(from, action, to)); return this; }
        public Builder gravityResponse(double multiplier) { this.gravityResponse = Math.max(0.0, multiplier); return this; }
        public Builder antiGravity(boolean v) { this.antiGravity = v; return this; }
        public Builder containers(@Nullable TagKey<Item> tag) { this.containers = tag; return this; }
        public Builder waterLike(boolean v) { this.waterLike = v; return this; }
        public Builder swimmable(boolean v) { this.swimmable = v; return this; }
        public Builder boatable(boolean v) { this.boatable = v; return this; }
        public Builder pushesEntities(boolean v) { this.pushesEntities = v; return this; }
        /** 0 cancels fall damage like water; 0.5 halves it; 1 keeps it. */
        public Builder fallDistanceModifier(float v) { this.fallDistanceModifier = v; return this; }
        public Builder explosionResistance(float v) { this.explosionResistance = v; return this; }
        /** Acts as a solid block for a body moving into it at this speed (m/s) or faster; 0 = never. @since 0.1.20 */
        public Builder solidAboveMps(double mps) { this.solidAboveMps = Math.max(0.0, mps); return this; }

        /** What the liquid leaves on a body that has been in it. @since 0.1.33 */
        public Builder coat(Coat coat) { this.coat = coat == null ? Coat.NONE : coat; return this; }

        public LiquidProperties build() {
            return new LiquidProperties(this);
        }
    }

    /** The id-or-#tag matchers the rules use. */
    static final class Matchers {
        private Matchers() {}

        static boolean matchesEntity(String matcher, Entity entity) {
            if (matcher == null || matcher.isEmpty()) return false;
            if (matcher.charAt(0) == '#') {
                ResourceLocation rl = ResourceLocation.tryParse(matcher.substring(1));
                return rl != null && entity.getType().is(TagKey.create(Registries.ENTITY_TYPE, rl));
            }
            ResourceLocation rl = ResourceLocation.tryParse(matcher);
            return rl != null && rl.equals(EntityType.getKey(entity.getType()));
        }

        static boolean matchesBlock(String matcher, BlockState state) {
            if (matcher == null || matcher.isEmpty()) return false;
            if (matcher.charAt(0) == '#') {
                ResourceLocation rl = ResourceLocation.tryParse(matcher.substring(1));
                return rl != null && state.is(TagKey.create(Registries.BLOCK, rl));
            }
            ResourceLocation rl = ResourceLocation.tryParse(matcher);
            return rl != null && rl.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
        }

        static boolean matchesItem(String matcher, ItemStack stack) {
            if (matcher == null || matcher.isEmpty() || stack.isEmpty()) return false;
            if (matcher.charAt(0) == '#') {
                ResourceLocation rl = ResourceLocation.tryParse(matcher.substring(1));
                return rl != null && stack.is(TagKey.create(Registries.ITEM, rl));
            }
            ResourceLocation rl = ResourceLocation.tryParse(matcher);
            return rl != null && rl.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
        }

        static List<String> none() {
            return Collections.emptyList();
        }
    }

    /** Resolves a block id to its block, or null. */
    @Nullable
    public static Block blockOf(@Nullable ResourceLocation id) {
        if (id == null) return null;
        return BuiltInRegistries.BLOCK.getOptional(id).orElse(null);
    }

    /** Resolves an item id to its item, or null. */
    @Nullable
    public static Item itemOf(@Nullable ResourceLocation id) {
        if (id == null) return null;
        return BuiltInRegistries.ITEM.getOptional(id).orElse(null);
    }
}
