package net.camacraft.camafy.liquid;

import net.camacraft.camafy.liquid.logging.FluidLogging;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * What happens when two liquids touch, the way vanilla's lava and water make cobblestone. A
 * reaction names two sides ({@link Matcher}: a liquid id, or a fluid tag such as a liquid mod's
 * "every hot liquid"), which side's block the {@link Outcome} replaces, and the outcome: a block,
 * another liquid, an explosion, a gas cloud of effects, or a handler of the mod's own.
 *
 * <p>A liquid mod's fluid blocks call {@link #tryReact} when they are placed or a neighbour
 * changes (what Forge's {@code FluidInteractionRegistry} does for vanilla). Lookup is symmetric
 * and the first registered match wins; specific ids before tags, so register the specific ones
 * first. Vanilla's lava + water is registered as the worked example (vanilla itself still applies
 * it; this table answers what it does).
 *
 * @since 0.1.17
 */
public final class LiquidReactions {

    /** Which side's block the outcome replaces: the first named liquid's, the second's, or both. */
    public enum Target { A, B, BOTH }

    /** A side of a reaction: one liquid by id, or any liquid in a fluid tag. */
    public record Matcher(@Nullable ResourceLocation id, @Nullable TagKey<Fluid> tag) {
        public static Matcher of(ResourceLocation liquidId) { return new Matcher(liquidId, null); }
        public static Matcher of(String liquidId) { return new Matcher(new ResourceLocation(liquidId), null); }
        public static Matcher tag(TagKey<Fluid> tag) { return new Matcher(null, tag); }
        public static Matcher tag(ResourceLocation tagId) { return new Matcher(null, TagKey.create(Registries.FLUID, tagId)); }

        public boolean matches(FluidState state) {
            if (state.isEmpty()) return false;
            if (tag != null) return state.is(tag);
            if (id == null) return false;
            LiquidProperties p = Liquids.of(state).orElse(null);
            if (p != null) return p.id().equals(id);
            ResourceLocation fluidId = BuiltInRegistries.FLUID.getKey(state.getType());
            return id.equals(fluidId);
        }

        /** Tags are less specific than ids; the registry keeps id-only reactions ahead of tag ones. */
        boolean isTag() { return tag != null; }
    }

    /** A mod's own reaction code, given both sides. */
    @FunctionalInterface
    public interface Handler {
        void react(Level level, BlockPos aPos, FluidState a, BlockPos bPos, FluidState b, Reaction reaction);
    }

    /** What a reaction produces. */
    public static final class Outcome {
        enum Kind { NOTHING, BLOCK, FLUID, EXPLOSION, GAS, CUSTOM }

        final Kind kind;
        @Nullable final Function<FluidState, BlockState> block;
        @Nullable final Fluid fluid;
        final float explosionPower;
        final boolean explosionFire;
        final List<LiquidProperties.EffectSpec> gasEffects;
        final float gasRadius;
        final int gasDuration;
        final int gasColor;
        @Nullable final Handler handler;

        private Outcome(Kind kind, @Nullable Function<FluidState, BlockState> block, @Nullable Fluid fluid,
                        float explosionPower, boolean explosionFire, List<LiquidProperties.EffectSpec> gasEffects,
                        float gasRadius, int gasDuration, int gasColor, @Nullable Handler handler) {
            this.kind = kind;
            this.block = block;
            this.fluid = fluid;
            this.explosionPower = explosionPower;
            this.explosionFire = explosionFire;
            this.gasEffects = List.copyOf(gasEffects);
            this.gasRadius = gasRadius;
            this.gasDuration = gasDuration;
            this.gasColor = gasColor;
            this.handler = handler;
        }

        /** The target block becomes this block. */
        public static Outcome block(BlockState state) { return block(s -> state); }
        /** The target block becomes a block chosen from the target's own fluid state (source or flowing). */
        public static Outcome block(Function<FluidState, BlockState> state) {
            return new Outcome(Kind.BLOCK, state, null, 0, false, List.of(), 0, 0, 0, null);
        }
        /** The target block becomes a source of this fluid. */
        public static Outcome fluid(Fluid fluid) {
            return new Outcome(Kind.FLUID, null, fluid, 0, false, List.of(), 0, 0, 0, null);
        }
        /** An explosion at the contact point (TNT is 4); both blocks are consumed. */
        public static Outcome explosion(float power, boolean fire) {
            return new Outcome(Kind.EXPLOSION, null, null, power, fire, List.of(), 0, 0, 0, null);
        }
        /** A lingering cloud of effects at the contact point; the target block becomes air. */
        public static Outcome gas(float radius, int durationTicks, int color, LiquidProperties.EffectSpec... effects) {
            return new Outcome(Kind.GAS, null, null, 0, false, List.of(effects), radius, durationTicks, color, null);
        }
        /** Anything else: the handler does it all. */
        public static Outcome custom(Handler handler) {
            return new Outcome(Kind.CUSTOM, null, null, 0, false, List.of(), 0, 0, 0, handler);
        }
        public static Outcome nothing() {
            return new Outcome(Kind.NOTHING, null, null, 0, false, List.of(), 0, 0, 0, null);
        }

        public boolean isExplosion() { return kind == Kind.EXPLOSION; }
        public boolean isGas() { return kind == Kind.GAS; }
    }

    /**
     * A reaction. {@code chance} is per contact check (1 = always); {@code fizz} plays vanilla's
     * extinguish hiss and smoke at the contact.
     */
    public record Reaction(Matcher a, Matcher b, Target target, Outcome outcome, double chance, boolean fizz) {
        public static Reaction of(Matcher a, Matcher b, Target target, Outcome outcome) {
            return new Reaction(a, b, target, outcome, 1.0, true);
        }
        public Reaction withChance(double chance) { return new Reaction(a, b, target, outcome, chance, fizz); }
        public Reaction quiet() { return new Reaction(a, b, target, outcome, chance, false); }
        int specificity() { return (a.isTag() ? 0 : 1) + (b.isTag() ? 0 : 1); }
    }

    /** A found reaction and which way round the asking fluid is. */
    public record Match(Reaction reaction, boolean askerIsA) {
        /** Whether the asking side's block is replaced. */
        public boolean replacesAsker() {
            Target t = reaction.target();
            return t == Target.BOTH || (askerIsA ? t == Target.A : t == Target.B);
        }
        /** Whether the other side's block is replaced. */
        public boolean replacesOther() {
            Target t = reaction.target();
            return t == Target.BOTH || (askerIsA ? t == Target.B : t == Target.A);
        }
    }

    private static final List<Reaction> REACTIONS = new CopyOnWriteArrayList<>();

    static {
        // vanilla's own rule, for the record: lava touching water becomes obsidian (a source) or cobblestone (flowing)
        register(Reaction.of(Matcher.of("minecraft:lava"), Matcher.of("minecraft:water"), Target.A,
                Outcome.block(lava -> lava.isSource() ? Blocks.OBSIDIAN.defaultBlockState() : Blocks.COBBLESTONE.defaultBlockState())));
    }

    private LiquidReactions() {}

    /** Registers a reaction. Id-only reactions are kept ahead of ones with tags, so they win ties. */
    public static Reaction register(Reaction reaction) {
        List<Reaction> copy = new ArrayList<>(REACTIONS);
        int at = copy.size();
        for (int i = 0; i < copy.size(); i++) {
            if (copy.get(i).specificity() < reaction.specificity()) { at = i; break; }
        }
        copy.add(at, reaction);
        REACTIONS.clear();
        REACTIONS.addAll(copy);
        return reaction;
    }

    public static List<Reaction> all() {
        return Collections.unmodifiableList(REACTIONS);
    }

    /** The reaction between two fluids, if any: {@code asker} first. */
    public static Optional<Match> find(FluidState asker, FluidState other) {
        if (asker.isEmpty() || other.isEmpty() || asker.getType().isSame(other.getType())) return Optional.empty();
        for (Reaction r : REACTIONS) {
            if (r.a().matches(asker) && r.b().matches(other)) return Optional.of(new Match(r, true));
            if (r.b().matches(asker) && r.a().matches(other)) return Optional.of(new Match(r, false));
        }
        return Optional.empty();
    }

    /**
     * Reacts the fluid at {@code pos} with the first neighbouring fluid it has a reaction with.
     * Call it from a fluid block's placement and neighbour-change hooks (server side); returns
     * true when a reaction ran and the caller should not go on spreading this tick.
     */
    public static boolean tryReact(Level level, BlockPos pos) {
        if (level.isClientSide()) return false;
        FluidState self = level.getFluidState(pos);
        if (self.isEmpty()) return false;
        for (Direction direction : Direction.values()) {
            BlockPos otherPos = pos.relative(direction);
            FluidState other = level.getFluidState(otherPos);
            if (other.isEmpty()) continue;
            Optional<Match> match = find(self, other);
            if (match.isEmpty()) continue;
            Reaction reaction = match.get().reaction();
            if (reaction.chance() < 1.0 && level.getRandom().nextDouble() >= reaction.chance()) continue;
            apply(level, pos, self, otherPos, other, match.get());
            return true;
        }
        return false;
    }

    /** Applies a found reaction between the asker at {@code pos} and the other fluid at {@code otherPos}. */
    public static void apply(Level level, BlockPos pos, FluidState self, BlockPos otherPos, FluidState other, Match match) {
        Reaction reaction = match.reaction();
        Outcome outcome = reaction.outcome();
        BlockPos aPos = match.askerIsA() ? pos : otherPos;
        BlockPos bPos = match.askerIsA() ? otherPos : pos;
        FluidState a = match.askerIsA() ? self : other;
        FluidState b = match.askerIsA() ? other : self;
        switch (outcome.kind) {
            case NOTHING -> { }
            case CUSTOM -> {
                if (outcome.handler != null) outcome.handler.react(level, aPos, a, bPos, b, reaction);
            }
            case EXPLOSION -> {
                double x = (aPos.getX() + bPos.getX()) * 0.5 + 0.5;
                double y = (aPos.getY() + bPos.getY()) * 0.5 + 0.5;
                double z = (aPos.getZ() + bPos.getZ()) * 0.5 + 0.5;
                // a block holding one of the liquids (a waterlogged or fluid-logged slab) loses the liquid, not itself
                FluidLogging.clearLiquid(level, aPos);
                FluidLogging.clearLiquid(level, bPos);
                level.explode(null, x, y, z, outcome.explosionPower, outcome.explosionFire, Level.ExplosionInteraction.BLOCK);
            }
            case GAS -> {
                if (match.replacesAsker()) FluidLogging.clearLiquid(level, pos);
                if (match.replacesOther()) FluidLogging.clearLiquid(level, otherPos);
                if (level instanceof ServerLevel server) {
                    AreaEffectCloud cloud = new AreaEffectCloud(server,
                            (aPos.getX() + bPos.getX()) * 0.5 + 0.5, Math.min(aPos.getY(), bPos.getY()), (aPos.getZ() + bPos.getZ()) * 0.5 + 0.5);
                    cloud.setRadius(outcome.gasRadius);
                    cloud.setDuration(outcome.gasDuration);
                    cloud.setRadiusPerTick(-outcome.gasRadius / Math.max(1, outcome.gasDuration));
                    cloud.setFixedColor(outcome.gasColor);
                    cloud.setParticle(ParticleTypes.EFFECT);
                    for (LiquidProperties.EffectSpec spec : outcome.gasEffects) {
                        MobEffect effect = BuiltInRegistries.MOB_EFFECT.get(spec.effect());
                        if (effect != null) cloud.addEffect(new MobEffectInstance(effect, spec.durationTicks(), spec.amplifier()));
                    }
                    server.addFreshEntity(cloud);
                }
            }
            case BLOCK, FLUID -> {
                if (match.replacesAsker()) replace(level, pos, self, outcome);
                if (match.replacesOther()) replace(level, otherPos, other, outcome);
            }
        }
        if (reaction.fizz()) {
            level.levelEvent(1501, pos, 0); // the lava-meets-water hiss and smoke
        }
    }

    private static void replace(Level level, BlockPos pos, FluidState was, Outcome outcome) {
        // a block holding the liquid (a waterlogged or fluid-logged slab) loses the liquid and stays: no result in its place
        if (FluidLogging.removeLiquid(level, pos)) return;
        BlockState result;
        if (outcome.kind == Outcome.Kind.FLUID) {
            Fluid f = outcome.fluid == null ? Fluids.EMPTY : outcome.fluid;
            result = f == Fluids.EMPTY ? Blocks.AIR.defaultBlockState() : f.defaultFluidState().createLegacyBlock();
        } else {
            result = outcome.block == null ? Blocks.AIR.defaultBlockState() : outcome.block.apply(was);
        }
        level.setBlock(pos, result, 3);
    }
}
