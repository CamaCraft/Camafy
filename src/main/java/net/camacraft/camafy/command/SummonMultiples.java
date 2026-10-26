package net.camacraft.camafy.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.ParsedCommandNode;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.Dynamic2CommandExceptionType;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.tree.CommandNode;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.CompoundTagArgument;
import net.minecraft.commands.arguments.ResourceArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.commands.SummonCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code /summon} with counts and riding stacks ({@code commands.summonMultiples} in camafy-common.toml, on;
 * {@code commands.summonLimit}, 1000). Vanilla's command stays as it is for plain input, tab completion included; on top
 * of it the entity argument may be a list: {@code pig*12} summons twelve pigs, {@code zombie,spider} a zombie riding a
 * spider (the rider first, then what it rides, as Essentials' {@code /spawnmob <mob>,<mount>}; any length: {@code a,b,c}
 * is a on b on c), and a count anywhere in the list repeats the whole stack ({@code zombie,spider*5} and
 * {@code zombie*5,spider} both give five stacks; several counts multiply). {@code [pos]} and {@code [nbt]} work as in
 * vanilla, the nbt applied to every entity (its {@code id} set per entry as vanilla sets it); mobs are finalized
 * ({@code MobSpawnType.COMMAND}) exactly when vanilla would, that is without nbt. The command returns how many entities
 * it made.
 *
 * <p><b>How.</b> Neither {@code *} nor {@code ,} is allowed in a resource location or a Brigadier word, a second
 * argument node under {@code summon} breaks the client's tab completion (two ask-server nodes under one parent: the
 * client cancels the first pending future and Brigadier's {@code allOf} never completes), and a custom argument type
 * needs a serializer every client would have to carry. So the list is read by vanilla's own entity argument:
 * {@code mixin.command.ResourceArgumentSummonMixin} lets {@code ResourceArgument#parse} consume the rest of the list after
 * the first id, for the entity-type registry only, checking every id and count ({@link #readRest}); and this class
 * re-registers {@code summon}'s three nodes with its own {@code executes}. Brigadier's {@code CommandNode.addChild}
 * merges same-named children (only the command is replaced, then the grandchildren are merged the same way), so
 * vanilla's nodes, argument types, suggestion provider and permission stay. The handler reads the list back from the
 * command's input text ({@link #spec}), since the parsed argument holds the first entity alone. A client without Camafy
 * shows the list in red (its own parse stops at the {@code *}), but the command runs on the server all the same. Since
 * 0.1.53.</p>
 */
public final class SummonMultiples {
    // English literals: a client without Camafy has no lang entry for a key of Camafy's; vanilla's keys are its own
    private static final SimpleCommandExceptionType ERROR_COUNT_EXPECTED = new SimpleCommandExceptionType(
            Component.literal("Expected a count after '*' (as in pig*12)"));
    private static final DynamicCommandExceptionType ERROR_COUNT_NOT_POSITIVE = new DynamicCommandExceptionType(
            n -> Component.literal("The count after '*' must be a whole number of 1 or more, not " + n));
    private static final SimpleCommandExceptionType ERROR_ID_EXPECTED = new SimpleCommandExceptionType(
            Component.literal("Expected an entity id after ',' (as in zombie,spider: the rider first, then what it rides)"));
    private static final Dynamic2CommandExceptionType ERROR_TOO_MANY = new Dynamic2CommandExceptionType(
            (n, limit) -> Component.literal("That would summon " + n + " entities; one command may summon at most " + limit
                    + " (commands.summonLimit in camafy-common.toml)"));
    private static final DynamicCommandExceptionType ERROR_NOT_SUMMONABLE = new DynamicCommandExceptionType(
            id -> Component.translatable("entity.not_summonable", id));
    private static final SimpleCommandExceptionType ERROR_FAILED = new SimpleCommandExceptionType(Component.translatable("commands.summon.failed"));
    private static final SimpleCommandExceptionType ERROR_DUPLICATE_UUID = new SimpleCommandExceptionType(Component.translatable("commands.summon.failed.uuid"));
    private static final SimpleCommandExceptionType INVALID_POSITION = new SimpleCommandExceptionType(Component.translatable("commands.summon.invalidPosition"));

    private SummonMultiples() {
    }

    public static void init(IEventBus forge) {
        forge.addListener((RegisterCommandsEvent e) -> register(e.getDispatcher(), e.getBuildContext()));
    }

    /** Whether the list syntax is read at all (the switch, live: the parse mixin asks it for every entity argument). */
    public static boolean enabled() {
        return CamafyConfig.summonMultiples();
    }

    /**
     * The same three nodes vanilla's {@code SummonCommand} registers, with this class's commands: merged onto vanilla's
     * by name, so nothing but the {@code executes} changes. Only onto an existing {@code summon}: registering a new one
     * would make a command without vanilla's permission.
     */
    private static void register(CommandDispatcher<CommandSourceStack> d, CommandBuildContext context) {
        if (!enabled()) return;
        CommandNode<CommandSourceStack> summon = d.getRoot().getChild("summon");
        if (summon == null || summon.getChild("entity") == null) {
            Camafy.LOGGER.info("[Camafy] no vanilla /summon to extend: counts and riding stacks stand down");
            return;
        }
        d.register(Commands.literal("summon")
                .then(Commands.argument("entity", ResourceArgument.resource(context, Registries.ENTITY_TYPE))
                        .executes(c -> summon(c, c.getSource().getPosition(), new CompoundTag(), true))
                        .then(Commands.argument("pos", Vec3Argument.vec3())
                                .executes(c -> summon(c, Vec3Argument.getVec3(c, "pos"), new CompoundTag(), true))
                                .then(Commands.argument("nbt", CompoundTagArgument.compoundTag())
                                        .executes(c -> summon(c, Vec3Argument.getVec3(c, "pos"), CompoundTagArgument.getCompoundTag(c, "nbt"), false))))));
    }

    // ---- the list ---------------------------------------------------------------------------------------------------

    /** A parsed list: the stack, rider first, and how many such stacks. */
    public record Spec(List<Holder.Reference<EntityType<?>>> stack, int repeats) {
        /** Vanilla's input: one entity, once. */
        public boolean plain() {
            return stack.size() == 1 && repeats == 1;
        }

        public int total() {
            return stack.size() * repeats;
        }
    }

    /**
     * Reads what follows the first entity id of a {@code /summon} list: {@code (*count)?(,id(*count)?)*}. The reader
     * stands right after the first id, on a {@code *} or {@code ,}, and is left right after the list (Brigadier then
     * wants a space or the end, as after any argument). Every further id must be a summonable entity type of
     * {@code lookup}, every count a whole number of 1 or more, and the stack times the counts at most
     * {@code commands.summonLimit}; anything else is a {@link CommandSyntaxException} with the input up to the fault.
     * Called by the parse mixin on both sides and again by the command handler, on the same text.
     */
    public static Spec readRest(StringReader reader, Holder.Reference<EntityType<?>> first, HolderLookup<EntityType<?>> lookup)
            throws CommandSyntaxException {
        List<Holder.Reference<EntityType<?>>> stack = new ArrayList<>(2);
        stack.add(first);
        long repeats = 1;
        int limit = CamafyConfig.summonLimit();
        while (reader.canRead()) {
            char next = reader.peek();
            if (next == '*') {
                reader.skip();
                repeats *= readCount(reader);
            } else if (next == ',') {
                reader.skip();
                if (!reader.canRead() || !ResourceLocation.isAllowedInResourceLocation(reader.peek())) throw ERROR_ID_EXPECTED.createWithContext(reader);
                int at = reader.getCursor();
                ResourceLocation id = ResourceLocation.read(reader);
                Holder.Reference<EntityType<?>> type = lookup.get(ResourceKey.create(Registries.ENTITY_TYPE, id)).orElse(null);
                if (type == null) {
                    reader.setCursor(at);
                    throw ResourceArgument.ERROR_UNKNOWN_RESOURCE.createWithContext(reader, id, Registries.ENTITY_TYPE.location());
                }
                if (!type.value().canSummon()) {
                    reader.setCursor(at);
                    throw ERROR_NOT_SUMMONABLE.createWithContext(reader, id.toString());
                }
                stack.add(type);
            } else {
                break;
            }
            // repeats stays at most limit here, so the product never overflows a long
            if (repeats * stack.size() > limit) throw ERROR_TOO_MANY.createWithContext(reader, repeats * stack.size(), limit);
        }
        return new Spec(List.copyOf(stack), (int) repeats);
    }

    private static int readCount(StringReader reader) throws CommandSyntaxException {
        if (!reader.canRead() || !StringReader.isAllowedNumber(reader.peek())) throw ERROR_COUNT_EXPECTED.createWithContext(reader);
        int at = reader.getCursor();
        int count = reader.readInt(); // Brigadier's own "Invalid integer" for 1.5 or a number past int
        if (count < 1) {
            reader.setCursor(at);
            throw ERROR_COUNT_NOT_POSITIVE.createWithContext(reader, count);
        }
        return count;
    }

    /**
     * The list the entity argument was typed as, read back from the command's input: the parsed argument holds the
     * first entity alone. Plain input (no {@code *} or {@code ,}) is that entity once.
     */
    private static Spec spec(CommandContext<CommandSourceStack> ctx, Holder.Reference<EntityType<?>> first) throws CommandSyntaxException {
        String raw = null;
        for (ParsedCommandNode<CommandSourceStack> node : ctx.getNodes()) {
            if ("entity".equals(node.getNode().getName())) {
                raw = node.getRange().get(ctx.getInput());
                break;
            }
        }
        if (raw == null || (raw.indexOf('*') < 0 && raw.indexOf(',') < 0)) return new Spec(List.of(first), 1);
        StringReader reader = new StringReader(raw);
        ResourceLocation.read(reader); // the first id, parsed already
        return readRest(reader, first, ctx.getSource().registryAccess().lookupOrThrow(Registries.ENTITY_TYPE));
    }

    // ---- the command ------------------------------------------------------------------------------------------------

    private static int summon(CommandContext<CommandSourceStack> ctx, Vec3 pos, CompoundTag nbt, boolean randomizeProperties)
            throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        Holder.Reference<EntityType<?>> first = ResourceArgument.getSummonableEntityType(ctx, "entity");
        Spec spec = spec(ctx, first);
        if (spec.plain()) {
            // vanilla's SummonCommand.spawnEntity, to the letter
            Entity entity = SummonCommand.createEntity(source, first, pos, nbt, randomizeProperties);
            source.sendSuccess(() -> Component.translatable("commands.summon.success", entity.getDisplayName()), true);
            return 1;
        }
        if (!Level.isInSpawnableBounds(BlockPos.containing(pos))) throw INVALID_POSITION.create();
        int limit = CamafyConfig.summonLimit();
        if (spec.total() > limit) throw ERROR_TOO_MANY.create(spec.total(), limit);
        ServerLevel level = source.getLevel();
        List<Entity> shown = new ArrayList<>(); // the first stack, for the message
        int made = 0;
        for (int r = 0; r < spec.repeats(); r++) {
            // built from the bottom up: each rider is put on the one under it before any of them is in the world, as
            // vanilla puts an nbt's Passengers on, so the whole stack arrives on the client riding
            List<Entity> stack = new ArrayList<>(spec.stack().size());
            Entity below = null;
            for (int i = spec.stack().size() - 1; i >= 0; i--) {
                Entity entity = create(level, spec.stack().get(i), pos, nbt, randomizeProperties);
                if (below != null) entity.startRiding(below, true);
                stack.add(0, entity);
                below = entity;
            }
            if (!level.tryAddFreshEntityWithPassengers(stack.get(stack.size() - 1))) throw ERROR_DUPLICATE_UUID.create();
            made += stack.size();
            if (shown.isEmpty()) shown.addAll(stack);
        }
        MutableComponent message = Component.literal(spec.repeats() == 1 ? "Summoned new " : "Summoned " + spec.repeats() + " new ");
        for (int i = 0; i < shown.size(); i++) {
            if (i > 0) message.append(" riding ");
            message.append(shown.get(i).getDisplayName());
        }
        source.sendSuccess(() -> message, true);
        return made;
    }

    /**
     * One entity as vanilla's {@code SummonCommand.createEntity} makes it (the nbt with the entry's {@code id}, moved
     * to the position, a mob finalized when no nbt was given), not yet in the world. Finalizing comes before the ride:
     * a zombie's own finalizing may seat it on a chicken, and the forced ride onto the stack's mount then moves it.
     */
    private static Entity create(ServerLevel level, Holder.Reference<EntityType<?>> type, Vec3 pos, CompoundTag nbt, boolean randomizeProperties)
            throws CommandSyntaxException {
        CompoundTag tag = nbt.copy();
        tag.putString("id", type.key().location().toString());
        Entity entity = EntityType.loadEntityRecursive(tag, level, e -> {
            e.moveTo(pos.x, pos.y, pos.z, e.getYRot(), e.getXRot());
            return e;
        });
        if (entity == null) throw ERROR_FAILED.create();
        if (randomizeProperties && entity instanceof Mob mob) {
            mob.finalizeSpawn(level, level.getCurrentDifficultyAt(entity.blockPosition()), MobSpawnType.COMMAND, null, null);
        }
        return entity;
    }
}
