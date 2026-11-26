package net.camacraft.camafy.portal;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.data.SavedDataUtil;
import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Dyed nether portals (patch {@code dyed_portals}): a lit nether portal takes any of the sixteen dye colours, the whole
 * portal at once, so a hub's portals to other servers can each have a colour of their own.
 *
 * <ul>
 *   <li><b>Who:</b> a creative player, or any player with the permission {@code camafy.portal.dye} (operator level 2),
 *       right-clicking a portal block with a dye (a {@code DyeItem}, or anything in a {@code forge:dyes/<colour>} tag).
 *       Outside creative the dye is used up (one per portal). <b>Sneaking</b> with a dye clears the portal back to
 *       vanilla's purple. Anyone else's dye does what it did before: nothing.</li>
 *   <li><b>The portal:</b> every nether portal block of the same axis joined to the one clicked in the portal's plane,
 *       in loaded chunks only, at most {@link PortalNet#MAX_BLOCKS} dyed blocks a dimension.</li>
 *   <li><b>Where it is kept:</b> in the dimension's saved data ({@code camafy_dyed_portals}: block position, dye), not in
 *       the block state or a block entity, so the block and the world's palettes stay vanilla's. A block that stops being
 *       a portal (its frame broken, a command, an explosion) loses its colour as it goes (by the neighbour update each
 *       such change makes); one changed without that update is dropped when a player next gets the dimension's colours.</li>
 *   <li><b>The clients</b> get their dimension's colours over {@code camafy:portals} ({@link PortalNet}) and draw the
 *       portal with a copy of its texture in the dye's colours, made on the client from the game's own
 *       ({@code client.portal}); its particles take the colour too. A client without Camafy, or with the patch off,
 *       sees purple.</li>
 *   <li><b>Staff:</b> {@code /camafy portal color <dye|clear> [<pos>]} for the portal looked at (up to 20 blocks away) or
 *       at a position, under the same permission.</li>
 * </ul>
 * Nothing else about portals changes: they light, break and carry players as before (CamaCraft Networking's portals
 * too). Server thread only.
 *
 * @since 0.1.128
 */
public final class DyedPortals {
    public static final String PATCH = "dyed_portals";
    private static final String NODE = "portal.dye";
    private static final int NODE_LEVEL = 2;
    private static final double COMMAND_REACH = 20.0;

    /** Each level's data, so the neighbour update of every block change asks a map and not the data storage. */
    private static final Map<ResourceKey<Level>, DyedPortalData> CACHE = new HashMap<>();
    /** Positions whose colour went this tick, per level: one message each at the end of the tick. */
    private static final Map<ResourceKey<Level>, LongArrayList> GONE = new LinkedHashMap<>();
    private static boolean registered;

    private DyedPortals() {}

    /** Whether the patch is on in this run. */
    public static boolean enabled() {
        return Patches.isOn(PATCH);
    }

    /** Called once from Camafy's mod constructor; registers nothing at all while the patch is off. */
    public static synchronized void init(IEventBus forge) {
        if (registered || !enabled()) return;
        registered = true;
        PortalNet.init();
        Permissions.entry(Camafy.MODID, NODE, NODE_LEVEL);
        forge.addListener(DyedPortals::onRightClick);
        forge.addListener(DyedPortals::onNeighborNotify);
        forge.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END && !GONE.isEmpty()) flushGone(e.getServer());
        });
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) resync(p);
        });
        forge.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) resync(p);
        });
        forge.addListener((PlayerEvent.PlayerRespawnEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) resync(p);
        });
        forge.addListener((LevelEvent.Unload e) -> {
            if (e.getLevel() instanceof ServerLevel level) {
                CACHE.remove(level.dimension());
                GONE.remove(level.dimension());
            }
        });
        forge.addListener((ServerStoppedEvent e) -> {
            CACHE.clear();
            GONE.clear();
        });
        forge.addListener(DyedPortals::registerCommands);
    }

    // ------------------------------------------------------------------ asking and changing

    /** The dye of a portal block, if it has one. */
    public static Optional<DyeColor> colourAt(ServerLevel level, BlockPos pos) {
        int dye = data(level).dyeAt(pos.asLong());
        return dye < 0 ? Optional.empty() : Optional.of(DyeColor.byId(dye));
    }

    /** Every dyed portal block of a level (a copy). */
    public static Map<BlockPos, DyeColor> all(ServerLevel level) {
        Map<BlockPos, DyeColor> out = new LinkedHashMap<>();
        data(level).dyes.long2ByteEntrySet().forEach(e -> out.put(BlockPos.of(e.getLongKey()), DyeColor.byId(e.getByteValue())));
        return out;
    }

    /**
     * Dyes the whole portal {@code pos} is a block of. How many of its blocks changed colour (0 when it had that colour
     * already), -1 when there is no portal block there (or the patch is off), -2 when the dimension would hold more dyed
     * blocks than it may.
     */
    public static int dye(ServerLevel level, BlockPos pos, DyeColor dye) {
        if (!enabled()) return -1;
        long[] portal = portalAt(level, pos);
        if (portal.length == 0) return -1;
        DyedPortalData data = data(level);
        int adding = 0;
        for (long p : portal) if (data.dyeAt(p) < 0) adding++;
        if (data.dyes.size() + adding > PortalNet.MAX_BLOCKS) return -2;
        LongArrayList changed = new LongArrayList();
        for (long p : portal) if (data.put(p, dye.getId())) changed.add(p);
        if (!changed.isEmpty()) send(level, new PortalNet.Change(id(level), (byte) dye.getId(), changed.toLongArray()));
        return changed.size();
    }

    /** Takes the colour off the whole portal {@code pos} is a block of. How many blocks lost one; -1 for no portal there. */
    public static int clear(ServerLevel level, BlockPos pos) {
        if (!enabled()) return -1;
        long[] portal = portalAt(level, pos);
        if (portal.length == 0) return -1;
        DyedPortalData data = data(level);
        LongArrayList changed = new LongArrayList();
        for (long p : portal) if (data.remove(p)) changed.add(p);
        if (!changed.isEmpty()) send(level, new PortalNet.Change(id(level), (byte) -1, changed.toLongArray()));
        return changed.size();
    }

    /** Whether a player may dye portals: in creative, or with the permission {@code camafy.portal.dye}. */
    public static boolean mayDye(ServerPlayer player) {
        return player.getAbilities().instabuild || Permissions.has(player, Camafy.MODID, NODE, NODE_LEVEL);
    }

    /**
     * The blocks of the portal {@code pos} is part of: the nether portal blocks of its axis joined to it in the portal's
     * plane, in loaded chunks; empty when {@code pos} is no portal block. Never loads or waits for a chunk.
     */
    public static long[] portalAt(ServerLevel level, BlockPos pos) {
        BlockState start = loadedState(level, pos);
        if (start == null || !start.is(Blocks.NETHER_PORTAL)) return new long[0];
        Direction.Axis axis = start.getValue(NetherPortalBlock.AXIS);
        Direction along = axis == Direction.Axis.X ? Direction.EAST : Direction.SOUTH;
        Direction[] ways = {Direction.UP, Direction.DOWN, along, along.getOpposite()};
        LongOpenHashSet seen = new LongOpenHashSet();
        LongArrayList out = new LongArrayList();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        seen.add(pos.asLong());
        queue.enqueue(pos.asLong());
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        while (!queue.isEmpty() && out.size() < PortalNet.MAX_BLOCKS) {
            long p = queue.dequeueLong();
            out.add(p);
            for (Direction way : ways) {
                at.set(p).move(way);
                long next = at.asLong();
                if (seen.contains(next)) continue;
                BlockState s = loadedState(level, at);
                if (s == null || !s.is(Blocks.NETHER_PORTAL) || s.getValue(NetherPortalBlock.AXIS) != axis) continue;
                seen.add(next);
                queue.enqueue(next);
            }
        }
        return out.toLongArray();
    }

    // ------------------------------------------------------------------ the dye in a player's hand

    private static void onRightClick(PlayerInteractEvent.RightClickBlock e) {
        if (!(e.getLevel() instanceof ServerLevel level) || !(e.getEntity() instanceof ServerPlayer player)) return;
        ItemStack stack = e.getItemStack();
        if (stack.isEmpty()) return;
        DyeColor dye = DyeColor.getColor(stack);
        if (dye == null) return;
        // vanilla checked the reach and that the player may use blocks here before the event; the chunk is loaded
        BlockState state = loadedState(level, e.getPos());
        if (state == null || !state.is(Blocks.NETHER_PORTAL) || !mayDye(player)) return;
        if (player.isSecondaryUseActive()) {
            int n = clear(level, e.getPos());
            player.displayClientMessage(Component.literal(n > 0 ? "Portal cleared (" + n + " blocks)" : "The portal has no dye"), true);
        } else {
            int n = dye(level, e.getPos(), dye);
            if (n > 0 && !player.getAbilities().instabuild) stack.shrink(1);
            player.displayClientMessage(Component.literal(n > 0 ? "Portal dyed " + name(dye) + " (" + n + " blocks)"
                    : n == -2 ? "This world has as many dyed portals as it may" : "The portal is " + name(dye) + " already"), true);
        }
        e.setCancellationResult(InteractionResult.SUCCESS);
        e.setCanceled(true);
    }

    // ------------------------------------------------------------------ colours go with their blocks

    /** Every block change that updates its neighbours, with the new state: a dyed block that is no portal now loses its colour. */
    private static void onNeighborNotify(BlockEvent.NeighborNotifyEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        DyedPortalData data = data(level);
        if (data.isEmpty()) return;
        long key = e.getPos().asLong();
        if (data.dyeAt(key) < 0 || e.getState().is(Blocks.NETHER_PORTAL)) return;
        data.remove(key);
        GONE.computeIfAbsent(level.dimension(), k -> new LongArrayList()).add(key);
    }

    private static void flushGone(MinecraftServer server) {
        for (Map.Entry<ResourceKey<Level>, LongArrayList> e : GONE.entrySet()) {
            ServerLevel level = server.getLevel(e.getKey());
            if (level != null && !e.getValue().isEmpty()) {
                send(level, new PortalNet.Change(e.getKey().location().toString(), (byte) -1, e.getValue().toLongArray()));
            }
        }
        GONE.clear();
    }

    // ------------------------------------------------------------------ to the clients

    /** The whole set of the player's dimension again: at log-in, on a change of dimension, after a respawn. */
    public static void resync(ServerPlayer player) {
        if (!PortalNet.NET.hasChannel(player)) return;
        ServerLevel level = player.serverLevel();
        DyedPortalData data = data(level);
        prune(level, data);
        long[] positions = new long[data.dyes.size()];
        byte[] dyes = new byte[positions.length];
        int i = 0;
        for (var entry : data.dyes.long2ByteEntrySet()) {
            positions[i] = entry.getLongKey();
            dyes[i] = entry.getByteValue();
            i++;
        }
        PortalNet.NET.toPlayer(player, new PortalNet.Replace(id(level), positions, dyes));
    }

    /** Drops the colours of blocks in loaded chunks that are no portal any more (changed without a neighbour update). */
    private static void prune(ServerLevel level, DyedPortalData data) {
        if (data.isEmpty()) return;
        LongArrayList stale = new LongArrayList();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (long p : data.dyes.keySet()) {
            BlockState s = loadedState(level, at.set(p));
            if (s != null && !s.is(Blocks.NETHER_PORTAL)) stale.add(p);
        }
        for (long p : stale) data.remove(p);
        if (!stale.isEmpty()) send(level, new PortalNet.Change(id(level), (byte) -1, stale.toLongArray()));
    }

    private static void send(ServerLevel level, Object message) {
        for (ServerPlayer p : level.players()) if (PortalNet.NET.hasChannel(p)) PortalNet.NET.toPlayer(p, message);
    }

    // ------------------------------------------------------------------ /camafy portal

    private static void registerCommands(RegisterCommandsEvent event) {
        List<String> words = new ArrayList<>();
        for (DyeColor c : DyeColor.values()) words.add(c.getName());
        words.add("clear");
        var colour = Commands.argument("colour", StringArgumentType.word())
                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(words, b))
                .executes(ctx -> colourCommand(ctx, null))
                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                        .executes(ctx -> colourCommand(ctx, BlockPosArgument.getLoadedBlockPos(ctx, "pos"))));
        event.getDispatcher().register(Commands.literal("camafy").then(Commands.literal("portal")
                .requires(Permissions.require(Camafy.MODID, NODE, NODE_LEVEL))
                .then(Commands.literal("color").then(colour))));
    }

    private static int colourCommand(CommandContext<CommandSourceStack> ctx, @Nullable BlockPos at) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        String word = StringArgumentType.getString(ctx, "colour").toLowerCase(Locale.ROOT);
        boolean clearing = word.equals("clear");
        DyeColor dye = clearing ? null : DyeColor.byName(word, null);
        if (dye == null && !clearing) {
            source.sendFailure(Component.literal("No dye named " + word + " (a dye colour, or clear)"));
            return 0;
        }
        ServerLevel level = source.getLevel();
        BlockPos pos = at;
        if (pos == null) {
            ServerPlayer player = source.getPlayerOrException();
            HitResult hit = player.pick(COMMAND_REACH, 1.0F, false);
            if (!(hit instanceof BlockHitResult block) || hit.getType() != HitResult.Type.BLOCK) {
                source.sendFailure(Component.literal("Look at a nether portal, or give its position"));
                return 0;
            }
            pos = block.getBlockPos();
        }
        int n = clearing ? clear(level, pos) : dye(level, pos, dye);
        if (n == -1) {
            source.sendFailure(Component.literal("No nether portal at " + pos.toShortString()));
            return 0;
        }
        if (n == -2) {
            source.sendFailure(Component.literal("This world has as many dyed portal blocks as it may (" + PortalNet.MAX_BLOCKS + ")"));
            return 0;
        }
        String where = pos.toShortString();
        String text = (clearing ? "Portal at " + where + " cleared" : "Portal at " + where + " dyed " + name(dye)) + " (" + n + " blocks changed)";
        source.sendSuccess(() -> Component.literal(text), true);
        return Math.max(1, n);
    }

    // ------------------------------------------------------------------ inside

    static DyedPortalData data(ServerLevel level) {
        return CACHE.computeIfAbsent(level.dimension(), k -> SavedDataUtil.get(level, DyedPortalData.NAME, DyedPortalData::load, DyedPortalData::new));
    }

    /** The block, or null when its chunk is not loaded (never loads or waits for one). */
    @Nullable
    private static BlockState loadedState(ServerLevel level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos)) return null;
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? null : chunk.getBlockState(pos);
    }

    private static String id(ServerLevel level) {
        return level.dimension().location().toString();
    }

    private static String name(DyeColor dye) {
        return dye.getName().replace('_', ' ');
    }
}
