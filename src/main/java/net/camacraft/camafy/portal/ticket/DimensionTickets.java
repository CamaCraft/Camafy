package net.camacraft.camafy.portal.ticket;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.command.CamafyCommands;
import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.world.Dimensions;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.context.ParsedArgument;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.coordinates.Coordinates;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.PortalShape;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.player.FillBucketEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.annotation.Nullable;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dimension tickets (patch {@code dimension_tickets}, {@code config/camafy-portals.json}): one item is the ticket to
 * other dimensions. A portal a player lights or builds forms only when its frame is prepared the way its mod has it and
 * the ticket is then used on it, and that uses the ticket up.
 *
 * <ul>
 *   <li><b>The Nether:</b> fire in an obsidian frame makes no portal by itself, whoever or whatever lit it (flint and
 *       steel, a fire charge, a dispenser, lava, spreading fire, lightning, a ghast): every fire the game places asks
 *       {@code BaseFireBlock.onPlace}, which posts Forge's {@code PortalSpawnEvent}, and that is refused here. The fire
 *       stays, as fire does on obsidian (it goes out after a while and is lit again). The ticket used on the fire, or on
 *       the frame block the fire stands on or against, forms the portal through the game's own {@code PortalShape}: any
 *       size and orientation vanilla takes, other mods' say through the same event. An item of another mod that
 *       fills a frame itself without a fire ({@code other_openers}: Spelunkery's Bottle o' Dimensional Tears) is
 *       refused on an empty frame.</li>
 *   <li><b>The Aether:</b> water in a glowstone frame makes no portal by itself: the Aether fills the frame from its
 *       listener of Forge's {@code NeighborNotifyEvent}, which is not called for a cancelled event, and the notification
 *       of a water source in an empty frame is cancelled here (the water stays and flows as water does). The ticket
 *       used on the frame beside the water fills the frame with the Aether's own shape code.</li>
 *   <li><b>The Undergarden:</b> its frame is lit by the ticket used on its bottom (or any inner face), through the
 *       mod's own {@code trySpawnPortal}; the mod's item lighting a frame without being the ticket is refused through
 *       the portal event the mod posts.</li>
 *   <li><b>The Twilight Forest:</b> the item thrown into the pool is whatever the mod's tag
 *       {@code twilightforest:portal/activator} holds (a pack puts the ticket in it; the mod takes it). The ticket used
 *       on the pool's floor or rim opens it the same way, through the mod's own {@code tryToCreatePortal}.</li>
 * </ul>
 *
 * <p><b>The far side is free.</b> In a dimension of {@code free_dimensions} (by default every dimension that is not of
 * the overworld kind; an entry with {@code !} in front takes a dimension out again, for a world whose ticket can be made
 * inside it: there the ticket is asked and used up as in the overworld) nothing here is asked: fire or water alone opens a portal as the mods have it, and an item of
 * {@code free_igniters} (flint and steel, a fire charge) used on an Undergarden frame or a Twilight Forest pool lights
 * it, since those two have no igniter but the ticket. So nobody who arrived without a ticket is kept in a dimension by
 * a broken return portal; the ticket is the price of opening a way out of the overworld, not of every portal. The
 * portal a mod builds on arrival is the mod's own and never asked for anything.
 *
 * <p><b>Never touched:</b> portals that exist (no hook on a portal block: a lit portal stays lit through neighbour
 * updates and chunk reloads), staff commands (portal blocks set by command were never asked; fire or water put in a
 * frame by a {@code /setblock} or {@code /fill} of permission level 2 opens the portal as before), and creative
 * players, who need no ticket and lose none ({@code creative_free}). A machine's player (a Create deployer) is a player without creative mode: fire it lights
 * makes no portal, a ticket in its hand opens one and is used up ({@code automation}); a dispenser has no way to use
 * an item on a block, so it never opens one.
 *
 * <p>Without a ticket item in the file nothing is gated. Nothing runs per tick: three event listeners that return at
 * once unless a portal is about to form, a ticket or igniter is used on a block, or a water source changes.
 */
public final class DimensionTickets {
    private DimensionTickets() {}

    public static final String PATCH = "dimension_tickets";
    public static final String FILE = "camafy-portals.json";
    private static final boolean SWITCH = !"false".equalsIgnoreCase(System.getProperty("camafy.dimensionTickets"));
    /** How near (blocks, squared) a player's click or bucket must be to a forming portal to count as its maker. */
    private static final int ACTOR_REACH_SQ = 2 * 2;
    private static final int HINT_EVERY_TICKS = 40;

    private static volatile boolean on;
    private static volatile TicketConfig config = TicketConfig.DEFAULTS;
    private static volatile boolean gateAether;
    private static volatile String lastError = "";
    /** Set while a portal is formed here with a ticket (or for free): the portal events of that moment pass. */
    private static final ThreadLocal<Boolean> TICKETED = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final Map<ResourceKey<Level>, Boolean> FREE = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> HINTED = new ConcurrentHashMap<>();

    // who last used an item on a block, placed a fire or emptied a bucket, where and when: the maker of a portal that
    // forms beside it in the same tick (the portal events carry no player)
    private static WeakReference<Player> actor = new WeakReference<>(null);
    private static ResourceKey<Level> actorWorld;
    private static long actorTime = Long.MIN_VALUE;
    private static long actorPos;

    // the block or box a staff /setblock or /fill names, in the tick it runs: fire or water it places opens a portal as
    // it always did (the event of a command comes before it runs, so the place is kept for that tick)
    private static ResourceKey<Level> commandWorld;
    private static long commandTick = Long.MIN_VALUE;
    private static BlockPos commandFrom = BlockPos.ZERO, commandTo = BlockPos.ZERO;

    private static volatile String lastOpened = "";
    private static int refused;

    // ---- questions ----------------------------------------------------------------------------------------------------

    public static boolean isOn() {
        return on;
    }

    /** Whether lighting a portal in this world needs no ticket ({@code free_dimensions}). */
    public static boolean isFree(Level level) {
        Boolean known = FREE.get(level.dimension());
        if (known != null) return known;
        TicketConfig c = config;
        boolean free = Dimensions.matches(level, c.freeIn) && !Dimensions.matches(level, c.notFreeIn);
        FREE.put(level.dimension(), free);
        return free;
    }

    /** Whether portals of this kind ({@link TicketConfig#KINDS}) need the ticket in this world. */
    public static boolean needsTicket(Level level, String kind) {
        return on && config.gates(kind) && !isFree(level);
    }

    // ---- the gates ----------------------------------------------------------------------------------------------------

    /** A Nether portal about to form from a fire, or an Undergarden portal from the mod's own item. */
    private static void onPortalSpawn(BlockEvent.PortalSpawnEvent e) {
        TicketConfig c = config;
        if (c.ticket == null || TICKETED.get()) return;
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        PortalShape shape = e.getPortalSize();
        if (shape == null) return;
        String kind;
        if (shape.getClass() == PortalShape.class) kind = TicketConfig.NETHER;
        else if (shape.getClass().getName().equals(TicketMods.Undergarden.SHAPE)) kind = TicketConfig.UNDERGARDEN;
        else return;
        if (!c.gates(kind) || isFree(level) || byCommand(level, e.getPos())) return;
        Player who = actorNear(level, e.getPos());
        if (who != null && c.creativeFree && who.getAbilities().instabuild) return;
        e.setCanceled(true);
        refused++;
        hint(who, "needs." + kind, c);
    }

    /** A water source changed: the Aether would fill an empty glowstone frame round it. */
    private static void onNeighborNotify(BlockEvent.NeighborNotifyEvent e) {
        if (!gateAether) return;
        BlockState state = e.getState();
        if (state.getBlock() != Blocks.WATER || !state.getFluidState().isSource()) return;
        if (!(e.getLevel() instanceof ServerLevel level) || TICKETED.get()) return;
        TicketConfig c = config;
        if (!c.gates(TicketConfig.AETHER) || isFree(level)) return;
        if (!TicketMods.Aether.ready() || !TicketMods.Aether.portalWorld(level)) return;
        BlockPos pos = e.getPos();
        if (byCommand(level, pos) || TicketMods.Aether.emptyFrame(level, pos) == null) return;
        Player who = actorNear(level, pos);
        if (who != null && c.creativeFree && who.getAbilities().instabuild) return;
        e.setCanceled(true);
        refused++;
        hint(who, "needs." + TicketConfig.AETHER, c);
    }

    // ---- the ticket (and, on the far side, an igniter) used on a block --------------------------------------------------

    private static void onUse(PlayerInteractEvent.RightClickBlock e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        TicketConfig c = config;
        if (c.ticket == null) return;
        Player player = e.getEntity();
        BlockPos pos = e.getPos();
        remember(player, level, pos);
        if (e.getUseItem() == Event.Result.DENY) return;
        ItemStack stack = e.getItemStack();
        if (stack.isEmpty() || player.isSpectator()) return;
        boolean ticket = c.isTicket(stack);
        if (!ticket && c.isOtherOpener(stack)) {
            refuseOpener(e, c, level, player);
            return;
        }
        if (!ticket && !c.isIgniter(stack)) return;
        boolean free = isFree(level);
        if (!free && !ticket) return; // an igniter where the ticket is asked: the game's own use, and the gates above
        if (player instanceof FakePlayer && !c.automation) return;
        Direction face = e.getFace() == null ? Direction.UP : e.getFace();
        if (!level.isLoaded(pos) || !level.mayInteract(player, pos) || !player.mayUseItemAt(pos.relative(face), face, stack)) return;

        String made = free ? lightFree(c, level, player, pos, face, stack) : useTicket(c, level, player, pos, face, stack);
        if (made == null) return;
        InteractionHand hand = e.getHand();
        boolean keeps = player.getAbilities().instabuild;
        if (!keeps) {
            if (!free) {
                if (c.kind(made).usedUp()) stack.shrink(1);
            } else if (!ticket) {
                if (stack.isDamageableItem()) stack.hurtAndBreak(1, player, p -> p.broadcastBreakEvent(hand));
                else stack.shrink(1);
            }
        }
        lastOpened = made + " in " + level.dimension().location() + " at " + pos.toShortString() + " by " + player.getGameProfile().getName()
                + (free ? " (free there)" : keeps ? " (creative)" : c.kind(made).usedUp() ? " (ticket used up)" : " (ticket kept)");
        Camafy.LOGGER.info("[Camafy] dimension tickets: {}", lastOpened);
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.SUCCESS);
    }

    /**
     * Another mod's item that fills a Nether frame by itself, without a fire and without the portal event (Spelunkery's
     * Bottle o' Dimensional Tears): refused on an empty frame where the ticket is needed; anywhere else it is the item's
     * own use.
     */
    private static void refuseOpener(PlayerInteractEvent.RightClickBlock e, TicketConfig c, ServerLevel level, Player player) {
        if (!c.gates(TicketConfig.NETHER) || isFree(level)) return;
        if (level.dimension() != Level.OVERWORLD && level.dimension() != Level.NETHER) return;
        if (c.creativeFree && player.getAbilities().instabuild) return;
        Direction face = e.getFace() == null ? Direction.UP : e.getFace();
        if (PortalShape.findEmptyPortalShape(level, e.getPos().relative(face), Direction.Axis.X).isEmpty()) return;
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.FAIL);
        refused++;
        hint(player, "needs." + TicketConfig.NETHER, c);
    }

    /** The ticket used where lighting needs it: the kind of portal that formed, or null. */
    @Nullable
    private static String useTicket(TicketConfig c, ServerLevel level, Player player, BlockPos pos, Direction face, ItemStack stack) {
        BlockPos beside = pos.relative(face);
        BlockState clicked = level.getBlockState(pos), next = level.getBlockState(beside);

        if (c.gates(TicketConfig.NETHER) && (level.dimension() == Level.OVERWORLD || level.dimension() == Level.NETHER)) {
            boolean bare = !c.kind(TicketConfig.NETHER).prepared();
            BlockPos at = clicked.getBlock() instanceof BaseFireBlock ? pos
                    : next.getBlock() instanceof BaseFireBlock || (bare && next.isAir()) ? beside : null;
            if (at != null && openNether(level, at)) {
                level.playSound(null, at, SoundEvents.PORTAL_TRIGGER, SoundSource.BLOCKS, 0.4f, 0.9f + level.random.nextFloat() * 0.3f);
                return TicketConfig.NETHER;
            }
            if (at == null && next.isAir() && PortalShape.findEmptyPortalShape(level, beside, Direction.Axis.X).isPresent()) {
                hint(player, "prepare." + TicketConfig.NETHER, c);
            }
        }
        if (c.gates(TicketConfig.AETHER) && TicketMods.Aether.ready() && TicketMods.Aether.portalWorld(level)) {
            boolean bare = !c.kind(TicketConfig.AETHER).prepared();
            BlockPos at = next.is(Blocks.WATER) || (bare && next.isAir()) ? beside : clicked.is(Blocks.WATER) ? pos : null;
            Object frame = at == null ? null : TicketMods.Aether.emptyFrame(level, at);
            if (frame != null && TicketMods.Aether.fill(frame)) {
                level.playSound(null, at, SoundEvents.PORTAL_TRIGGER, SoundSource.BLOCKS, 0.4f, 1.1f + level.random.nextFloat() * 0.3f);
                return TicketConfig.AETHER;
            }
            if (at == null && next.isAir() && TicketMods.Aether.emptyFrame(level, beside) != null) {
                hint(player, "prepare." + TicketConfig.AETHER, c);
            }
        }
        if (c.gates(TicketConfig.UNDERGARDEN) && lightUndergarden(level, pos, beside)) return TicketConfig.UNDERGARDEN;
        if (c.gates(TicketConfig.TWILIGHT) && openTwilight(level, player, pos, beside, stack)) return TicketConfig.TWILIGHT;
        return null;
    }

    /** An igniter (or the ticket) used where lighting is free: the two frames that have no igniter but the ticket. */
    @Nullable
    private static String lightFree(TicketConfig c, ServerLevel level, Player player, BlockPos pos, Direction face, ItemStack stack) {
        BlockPos beside = pos.relative(face);
        if (c.gates(TicketConfig.UNDERGARDEN) && lightUndergarden(level, pos, beside)) return TicketConfig.UNDERGARDEN;
        if (c.gates(TicketConfig.TWILIGHT) && openTwilight(level, player, pos, beside, stack)) return TicketConfig.TWILIGHT;
        return null;
    }

    private static boolean openNether(ServerLevel level, BlockPos at) {
        Optional<PortalShape> shape = PortalShape.findEmptyPortalShape(level, at, Direction.Axis.X);
        if (shape.isEmpty()) return false;
        TICKETED.set(Boolean.TRUE);
        try {
            shape = ForgeEventFactory.onTrySpawnPortal(level, at, shape); // another mod may still refuse it
        } finally {
            TICKETED.set(Boolean.FALSE);
        }
        if (shape.isEmpty()) return false;
        shape.get().createPortalBlocks();
        return true;
    }

    private static boolean lightUndergarden(ServerLevel level, BlockPos pos, BlockPos beside) {
        if (!TicketMods.Undergarden.ready() || !TicketMods.Undergarden.portalWorld(level)) return false;
        TICKETED.set(Boolean.TRUE);
        try {
            if (TicketMods.Undergarden.light(level, beside)) return true;
            BlockPos above = pos.above();
            return !above.equals(beside) && TicketMods.Undergarden.light(level, above);
        } finally {
            TICKETED.set(Boolean.FALSE);
        }
    }

    private static boolean openTwilight(ServerLevel level, Player player, BlockPos pos, BlockPos beside, ItemStack stack) {
        if (!TicketMods.Twilight.ready()) return false;
        BlockPos at = TicketMods.Twilight.pool(level.getBlockState(beside)) ? beside
                : TicketMods.Twilight.pool(level.getBlockState(pos.above())) ? pos.above()
                : TicketMods.Twilight.pool(level.getBlockState(pos)) ? pos : null;
        if (at == null || !TicketMods.Twilight.portalWorld(level, player)) return false;
        // the mod opens a pool for an item lying in it and takes one of that item: a copy stands in, never in the world
        ItemEntity thrown = new ItemEntity(level, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, stack.copyWithCount(1));
        return TicketMods.Twilight.open(level, at, thrown, player);
    }

    // ---- who did it ---------------------------------------------------------------------------------------------------

    private static void remember(Player player, ServerLevel level, BlockPos pos) {
        if (actor.get() != player) actor = new WeakReference<>(player);
        actorWorld = level.dimension();
        actorTime = level.getGameTime();
        actorPos = pos.asLong();
    }

    private static void onPlace(BlockEvent.EntityPlaceEvent e) {
        if (config.ticket == null || !(e.getEntity() instanceof Player player)) return;
        if (!(e.getLevel() instanceof ServerLevel level) || !(e.getPlacedBlock().getBlock() instanceof BaseFireBlock)) return;
        remember(player, level, e.getPos());
    }

    private static void onBucket(FillBucketEvent e) {
        if (config.ticket == null || !(e.getLevel() instanceof ServerLevel level)) return;
        if (e.getTarget() instanceof BlockHitResult hit) remember(e.getEntity(), level, hit.getBlockPos());
    }

    /** A staff {@code /setblock} or {@code /fill} about to run: where it places blocks. */
    private static void onCommand(CommandEvent e) {
        if (config.ticket == null) return;
        try {
            CommandContextBuilder<CommandSourceStack> context = e.getParseResults().getContext();
            CommandSourceStack source = context.getSource();
            if (context.getNodes().isEmpty() || !source.hasPermission(2)) return;
            String root = context.getNodes().get(0).getNode().getName();
            Map<String, ParsedArgument<CommandSourceStack, ?>> args = context.getArguments();
            BlockPos from, to;
            if (root.equals("setblock") && args.get("pos") != null && args.get("pos").getResult() instanceof Coordinates at) {
                from = to = at.getBlockPos(source);
            } else if (root.equals("fill") && args.get("from") != null && args.get("to") != null
                    && args.get("from").getResult() instanceof Coordinates a && args.get("to").getResult() instanceof Coordinates b) {
                from = a.getBlockPos(source);
                to = b.getBlockPos(source);
            } else {
                return;
            }
            commandWorld = source.getLevel().dimension();
            commandTick = source.getLevel().getGameTime();
            commandFrom = new BlockPos(Math.min(from.getX(), to.getX()), Math.min(from.getY(), to.getY()), Math.min(from.getZ(), to.getZ()));
            commandTo = new BlockPos(Math.max(from.getX(), to.getX()), Math.max(from.getY(), to.getY()), Math.max(from.getZ(), to.getZ()));
        } catch (RuntimeException ignored) {
            // a command that doesn't parse as expected is no staff placement
        }
    }

    private static boolean byCommand(ServerLevel level, BlockPos pos) {
        return commandTick == level.getGameTime() && commandWorld == level.dimension()
                && pos.getX() >= commandFrom.getX() && pos.getX() <= commandTo.getX()
                && pos.getY() >= commandFrom.getY() && pos.getY() <= commandTo.getY()
                && pos.getZ() >= commandFrom.getZ() && pos.getZ() <= commandTo.getZ();
    }

    /** The player who acted within reach of {@code pos} in this tick, or null. */
    @Nullable
    private static Player actorNear(ServerLevel level, BlockPos pos) {
        if (actorTime != level.getGameTime() || actorWorld != level.dimension()) return null;
        if (BlockPos.of(actorPos).distSqr(pos) > ACTOR_REACH_SQ) return null;
        return actor.get();
    }

    private static final Map<String, String> ENGLISH = Map.of(
            "needs.nether", "The portal needs %s: use it on the fire",
            "needs.aether", "The portal needs %s: use it on the frame beside the water",
            "needs.undergarden", "The portal needs %s: use it on the frame",
            "prepare.nether", "Light a fire in the frame first, then use %s on it",
            "prepare.aether", "Put water in the frame first, then use %s on the frame beside it");

    /** One action-bar line, at most every two seconds per player; nothing for a machine's player. */
    private static void hint(@Nullable Player who, String key, TicketConfig c) {
        if (!c.hint || !(who instanceof ServerPlayer player) || player instanceof FakePlayer || player.connection == null) return;
        long now = player.serverLevel().getGameTime();
        Long last = HINTED.get(player.getUUID());
        if (last != null && now - last >= 0 && now - last < HINT_EVERY_TICKS) return;
        HINTED.put(player.getUUID(), now);
        Item item = c.ticketItem();
        Component name = item == null ? Component.literal(String.valueOf(c.ticket)) : new ItemStack(item).getHoverName();
        player.displayClientMessage(Component.translatableWithFallback("camafy.portalticket." + key, ENGLISH.get(key), name), true);
    }

    // ---- the file -----------------------------------------------------------------------------------------------------

    /** The file: {@code config/camafy-portals.json}, or for a test run the one {@code -Dcamafy.portalsFile} names. */
    public static Path path() {
        String other = System.getProperty("camafy.portalsFile");
        return other == null || other.isBlank() ? FMLPaths.CONFIGDIR.get().resolve(FILE) : Path.of(other);
    }

    /** Reads the file (writing the default when there is none); "" or what went wrong. */
    public static synchronized String reload() {
        Path file = path();
        try {
            if (!Files.exists(file)) Files.writeString(file, TicketConfig.defaultFile(), StandardCharsets.UTF_8);
            use(TicketConfig.fromJsonText(Files.readString(file, StandardCharsets.UTF_8)));
            lastError = "";
            Camafy.LOGGER.info("[Camafy] dimension tickets: {} ({})", config, on ? "on" : "off");
            return "";
        } catch (IOException | RuntimeException ex) {
            lastError = ex.getMessage() == null ? ex.toString() : ex.getMessage();
            Camafy.LOGGER.warn("[Camafy] dimension tickets: {} couldn't be read, the settings in force stay: {}", FILE, lastError);
            return lastError;
        }
    }

    /** Puts settings in force (the file's, or a test's). */
    public static void use(TicketConfig read) {
        config = read;
        FREE.clear();
        gateAether = on && read.gates(TicketConfig.AETHER);
    }

    /** Settings from the file's text, for tests. */
    public static TicketConfig parse(String json) {
        return TicketConfig.fromJsonText(json);
    }

    public static TicketConfig settings() {
        return config;
    }

    /** One line of state for {@code /portalticket status}. */
    public static String status() {
        return (on ? "on" : "off (patch " + PATCH + (SWITCH ? "" : ", -Dcamafy.dimensionTickets=false") + ")") + "; " + config
                + "; " + refused + " portals refused since the start"
                + (lastOpened.isEmpty() ? "" : "; last opened: " + lastOpened)
                + (lastError.isEmpty() ? "" : "; " + FILE + ": " + lastError);
    }

    /** How many portals were refused for want of a ticket since the start (tests). */
    public static int refused() {
        return refused;
    }

    // ---- lifecycle ----------------------------------------------------------------------------------------------------

    public static void init(IEventBus forge) {
        on = SWITCH && Patches.isOn(PATCH);
        CamafyCommands.add("portalticket", "the ticket item portals to other dimensions need: status, reload");
        forge.addListener((RegisterCommandsEvent e) -> TicketCommand.register(e.getDispatcher()));
        forge.addListener((ServerAboutToStartEvent e) -> reload());
        if (!on) return;
        forge.addListener(EventPriority.NORMAL, (BlockEvent.PortalSpawnEvent e) -> onPortalSpawn(e));
        // before the Aether's own listener, which is not called for a cancelled event
        forge.addListener(EventPriority.HIGHEST, (BlockEvent.NeighborNotifyEvent e) -> onNeighborNotify(e));
        // after the protections (claims, safe areas, item bans), which act at HIGH and above
        forge.addListener(EventPriority.LOW, (PlayerInteractEvent.RightClickBlock e) -> onUse(e));
        forge.addListener(EventPriority.LOWEST, (BlockEvent.EntityPlaceEvent e) -> onPlace(e));
        forge.addListener(EventPriority.LOWEST, (FillBucketEvent e) -> onBucket(e));
        forge.addListener(EventPriority.LOWEST, (CommandEvent e) -> onCommand(e));
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> HINTED.remove(e.getEntity().getUUID()));
        forge.addListener((ServerStoppedEvent e) -> {
            FREE.clear();
            HINTED.clear();
            actor = new WeakReference<>(null);
            actorTime = Long.MIN_VALUE;
        });
    }
}
