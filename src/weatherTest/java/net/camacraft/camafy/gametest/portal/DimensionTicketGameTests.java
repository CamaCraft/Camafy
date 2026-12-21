package net.camacraft.camafy.gametest.portal;

import com.mojang.authlib.GameProfile;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.portal.ticket.DimensionTickets;
import net.camacraft.camafy.protection.LoginProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

/**
 * Dimension tickets ({@link DimensionTickets}, patch {@code dimension_tickets}) on the Nether's portal, the one kind that
 * needs no other mod: an obsidian frame in the air over the test's floor (four wide, five high, two by three inside),
 * players placed as a joining player is and clicking through the game's own {@code ServerPlayerGameMode.useItemOn}.
 * The ticket of these tests is an amethyst shard. Each test puts its settings in force and reads the file again when it
 * ends (the gametest world's file names no ticket); every test is a batch of its own, so they never overlap.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class DimensionTicketGameTests {
    private static final String FLOOR = "weather_floor";
    private static final String TICKET = "{\"ticket\": \"minecraft:amethyst_shard\"}";
    /** The frame's lower west corner, and the cell inside it that fire is lit in (on the bottom row's obsidian). */
    private static final BlockPos FRAME = new BlockPos(0, 5, 1);
    private static final BlockPos BOTTOM = FRAME.offset(1, 0, 0);
    private static final BlockPos INSIDE = FRAME.offset(1, 1, 0);

    private static ServerPlayer player(GameTestHelper h, String name, boolean creative) {
        ServerLevel level = h.getLevel();
        ServerPlayer p = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), name));
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection); // a live channel: Forge's login reads its pipeline
        level.getServer().getPlayerList().placeNewPlayer(connection, p);
        p.setGameMode(creative ? GameType.CREATIVE : GameType.SURVIVAL);
        Vec3 at = h.absoluteVec(Vec3.atBottomCenterOf(FRAME.offset(1, 1, 2)));
        p.teleportTo(level, at.x, at.y, at.z, 180f, 30f);
        LoginProtection.end(p, "the test");
        return p;
    }

    private static void leave(ServerPlayer p) {
        if (p.getServer() != null && p.getServer().getPlayerList().getPlayer(p.getUUID()) == p) p.getServer().getPlayerList().remove(p);
    }

    private static void frame(GameTestHelper h) {
        for (int dx = 0; dx <= 3; dx++) {
            for (int dy = 0; dy <= 4; dy++) {
                boolean edge = dx == 0 || dx == 3 || dy == 0 || dy == 4;
                h.setBlock(FRAME.offset(dx, dy, 0), edge ? Blocks.OBSIDIAN : Blocks.AIR);
            }
        }
    }

    private static void clear(GameTestHelper h) {
        for (int dx = -1; dx <= 4; dx++) {
            for (int dy = 0; dy <= 4; dy++) {
                for (int dz = -2; dz <= 2; dz++) h.setBlock(FRAME.offset(dx, dy, dz), Blocks.AIR);
            }
        }
    }

    /** {@code p} uses {@code item} on {@code face} of the block at {@code rel}, as a click does. */
    private static InteractionResult use(GameTestHelper h, ServerPlayer p, ItemStack item, BlockPos rel, Direction face) {
        p.setItemInHand(InteractionHand.MAIN_HAND, item);
        BlockPos abs = h.absolutePos(rel);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(abs).relative(face, 0.5), face, abs, false);
        return p.gameMode.useItemOn(p, p.serverLevel(), item, InteractionHand.MAIN_HAND, hit);
    }

    private static boolean fire(GameTestHelper h, BlockPos rel) {
        return h.getBlockState(rel).getBlock() instanceof BaseFireBlock;
    }

    /** How many of the six cells inside the frame are portal. */
    private static int portal(GameTestHelper h) {
        int n = 0;
        for (int dx = 1; dx <= 2; dx++) {
            for (int dy = 1; dy <= 3; dy++) if (h.getBlockState(FRAME.offset(dx, dy, 0)).is(Blocks.NETHER_PORTAL)) n++;
        }
        return n;
    }

    /** The settings in force, the frame built, and both undone when the test ends, pass or fail. */
    private static boolean start(GameTestHelper h, String json, int timeout, Runnable restore) {
        if (!DimensionTickets.isOn()) {
            h.fail("dimension tickets aren't on (patch dimension_tickets)");
            return false;
        }
        DimensionTickets.use(DimensionTickets.parse(json));
        frame(h);
        h.runAtTickTime(timeout - 2, () -> end(h, restore));
        return true;
    }

    private static void end(GameTestHelper h, Runnable restore) {
        restore.run();
        clear(h);
        DimensionTickets.reload();
    }

    @GameTest(template = FLOOR, batch = "camafy_ticket_flint", timeoutTicks = 100)
    public static void aFireLitByHandOpensNoPortalAndTheTicketOnItDoes(GameTestHelper h) {
        ServerPlayer p = player(h, "Lighter", false);
        if (!start(h, TICKET, 100, () -> leave(p))) return;
        h.runAtTickTime(5, () -> {
            int before = DimensionTickets.refused();
            use(h, p, new ItemStack(Items.FLINT_AND_STEEL), BOTTOM, Direction.UP);
            if (!fire(h, INSIDE)) h.fail("the flint and steel lit no fire in the frame: " + h.getBlockState(INSIDE));
            if (portal(h) != 0) h.fail("a fire alone opened the portal");
            if (DimensionTickets.refused() != before + 1) h.fail("no portal was refused");
        });
        h.runAtTickTime(8, () -> {
            // a fire charge beside the first fire: another fire, still no portal
            use(h, p, new ItemStack(Items.FIRE_CHARGE), BOTTOM.east(), Direction.UP);
            if (!fire(h, INSIDE.east())) h.fail("the fire charge lit no fire: " + h.getBlockState(INSIDE.east()));
            if (portal(h) != 0) h.fail("a fire charge opened the portal");
        });
        h.runAtTickTime(12, () -> {
            ItemStack tickets = new ItemStack(Items.AMETHYST_SHARD, 2);
            InteractionResult answer = use(h, p, tickets, BOTTOM, Direction.UP);
            if (portal(h) != 6) h.fail("the ticket on the fire opened " + portal(h) + " of 6 portal blocks (" + answer + ")");
            if (answer != InteractionResult.SUCCESS) h.fail("the click's answer: " + answer);
            ItemStack left = p.getMainHandItem();
            if (!left.is(Items.AMETHYST_SHARD) || left.getCount() != 1) h.fail("the ticket wasn't used up: " + left);
        });
        h.runAtTickTime(30, () -> {
            if (portal(h) != 6) h.fail("the portal went out: " + portal(h) + " of 6");
            end(h, () -> leave(p));
            h.succeed();
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_ticket_on_fire_block", timeoutTicks = 100)
    public static void theTicketUsedOnTheFireItselfOpensThePortal(GameTestHelper h) {
        ServerPlayer p = player(h, "Clicker", false);
        if (!start(h, TICKET, 100, () -> leave(p))) return;
        h.runAtTickTime(5, () -> {
            // a cold frame first: the ticket opens nothing there and is kept
            InteractionResult cold = use(h, p, new ItemStack(Items.AMETHYST_SHARD), BOTTOM, Direction.UP);
            if (portal(h) != 0) h.fail("the ticket opened a frame without fire (" + cold + ")");
            if (p.getMainHandItem().getCount() != 1) h.fail("the ticket was taken by a cold frame");
            h.getLevel().setBlockAndUpdate(h.absolutePos(INSIDE), Blocks.FIRE.defaultBlockState());
            if (portal(h) != 0) h.fail("a fire placed by nobody opened the portal");
            use(h, p, new ItemStack(Items.AMETHYST_SHARD), INSIDE, Direction.UP);
            if (portal(h) != 6) h.fail("the ticket on the fire block opened " + portal(h) + " of 6");
            if (!p.getMainHandItem().isEmpty()) h.fail("the ticket wasn't used up: " + p.getMainHandItem());
            end(h, () -> leave(p));
            h.succeed();
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_ticket_bare_frame", timeoutTicks = 100)
    public static void aKindThatNeedsNoPreparedFrameOpensByTheTicketAloneAndAKeptTicketStays(GameTestHelper h) {
        ServerPlayer p = player(h, "Barehand", false);
        String json = "{\"ticket\": \"minecraft:amethyst_shard\", \"portals\": {\"nether\": {\"prepared\": false, \"used_up\": false}}}";
        if (!start(h, json, 100, () -> leave(p))) return;
        h.runAtTickTime(5, () -> {
            use(h, p, new ItemStack(Items.AMETHYST_SHARD), BOTTOM, Direction.UP);
            if (portal(h) != 6) h.fail("the ticket on the bare frame opened " + portal(h) + " of 6");
            if (p.getMainHandItem().getCount() != 1) h.fail("a ticket that is not used up was taken");
            end(h, () -> leave(p));
            h.succeed();
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_ticket_dispenser", timeoutTicks = 100)
    public static void aDispensersFireOpensNoPortal(GameTestHelper h) {
        if (!start(h, TICKET, 100, () -> {})) return;
        BlockPos dispenser = INSIDE.north();
        h.setBlock(dispenser, Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.SOUTH));
        if (h.getBlockEntity(dispenser) instanceof DispenserBlockEntity be) be.setItem(0, new ItemStack(Items.FLINT_AND_STEEL));
        h.runAtTickTime(3, () -> h.setBlock(dispenser.above(), Blocks.REDSTONE_BLOCK));
        h.runAtTickTime(20, () -> {
            if (!fire(h, INSIDE)) h.fail("the dispenser lit no fire: " + h.getBlockState(INSIDE));
            if (portal(h) != 0) h.fail("a dispenser's fire opened the portal");
            // lava, lightning, a ghast and spreading fire all end in the same placing of a fire block
            h.getLevel().setBlockAndUpdate(h.absolutePos(INSIDE.east()), Blocks.FIRE.defaultBlockState());
            if (portal(h) != 0) h.fail("a fire placed by the world opened the portal");
            end(h, () -> {});
            h.succeed();
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_ticket_creative", timeoutTicks = 100)
    public static void aCreativePlayerNeedsNoTicketAndLosesNone(GameTestHelper h) {
        ServerPlayer p = player(h, "Builder", true);
        if (!start(h, TICKET, 100, () -> leave(p))) return;
        h.runAtTickTime(5, () -> {
            use(h, p, new ItemStack(Items.FLINT_AND_STEEL), BOTTOM, Direction.UP);
            if (portal(h) != 6) h.fail("a creative player's fire opened " + portal(h) + " of 6");
        });
        h.runAtTickTime(8, () -> {
            // a second frame's worth: out, lit by the world (no portal), then the creative player's ticket, which is kept
            frame(h);
            h.getLevel().setBlockAndUpdate(h.absolutePos(INSIDE), Blocks.FIRE.defaultBlockState());
        });
        h.runAtTickTime(10, () -> {
            if (portal(h) != 0) h.fail("a fire placed by the world a tick after a creative click opened the portal");
            use(h, p, new ItemStack(Items.AMETHYST_SHARD), BOTTOM, Direction.UP);
            if (portal(h) != 6) h.fail("a creative player's ticket opened " + portal(h) + " of 6");
            if (p.getMainHandItem().getCount() != 1) h.fail("a creative player's ticket was taken");
            end(h, () -> leave(p));
            h.succeed();
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_ticket_free_side", timeoutTicks = 100)
    public static void whereLightingIsFreeAFireAloneOpensThePortal(GameTestHelper h) {
        ServerPlayer p = player(h, "Farsider", false);
        // the gametest world is the overworld: named free, it stands for the far side of a portal
        String json = "{\"ticket\": \"minecraft:amethyst_shard\", \"free_dimensions\": [\"minecraft:overworld\"]}";
        if (!start(h, json, 100, () -> leave(p))) return;
        h.runAtTickTime(5, () -> {
            if (!DimensionTickets.isFree(h.getLevel())) h.fail("the world isn't free");
            use(h, p, new ItemStack(Items.FLINT_AND_STEEL), BOTTOM, Direction.UP);
            if (portal(h) != 6) h.fail("fire alone opened " + portal(h) + " of 6 where lighting is free");
            // a world taken out of the free ones again (its ticket can be made inside it): the ticket is asked there
            frame(h);
            DimensionTickets.use(DimensionTickets.parse("{\"ticket\": \"minecraft:amethyst_shard\", \"free_dimensions\": [\"kind:overworld\", \"!minecraft:overworld\"]}"));
            if (DimensionTickets.isFree(h.getLevel())) h.fail("a world named with ! is still free");
        });
        h.runAtTickTime(8, () -> {
            use(h, p, new ItemStack(Items.FLINT_AND_STEEL), BOTTOM, Direction.UP);
            if (portal(h) != 0) h.fail("fire alone opened the portal in a world taken out of the free ones");
            use(h, p, new ItemStack(Items.AMETHYST_SHARD), BOTTOM, Direction.UP);
            if (portal(h) != 6) h.fail("the ticket opened " + portal(h) + " of 6 in a world taken out of the free ones");
            if (!p.getMainHandItem().isEmpty()) h.fail("the ticket wasn't used up there: " + p.getMainHandItem());
            end(h, () -> leave(p));
            h.succeed();
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_ticket_none", timeoutTicks = 100)
    public static void withoutATicketItemAndForAKindLeftOutTheGameIsAsItWas(GameTestHelper h) {
        ServerPlayer p = player(h, "Vanilla", false);
        if (!start(h, "{\"ticket\": \"\"}", 100, () -> leave(p))) return;
        h.runAtTickTime(5, () -> {
            use(h, p, new ItemStack(Items.FLINT_AND_STEEL), BOTTOM, Direction.UP);
            if (portal(h) != 6) h.fail("without a ticket item fire opened " + portal(h) + " of 6");
            frame(h);
            DimensionTickets.use(DimensionTickets.parse("{\"ticket\": \"minecraft:amethyst_shard\", \"portals\": {\"nether\": {\"needs_ticket\": false}}}"));
            h.getLevel().setBlockAndUpdate(h.absolutePos(INSIDE), Blocks.FIRE.defaultBlockState());
            if (portal(h) != 6) h.fail("a kind that needs no ticket opened " + portal(h) + " of 6");
            end(h, () -> leave(p));
            h.succeed();
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_ticket_command", timeoutTicks = 100)
    public static void aStaffSetblockOfFireOpensThePortalAsBefore(GameTestHelper h) {
        if (!start(h, TICKET, 100, () -> {})) return;
        h.runAtTickTime(3, () -> {
            ServerLevel level = h.getLevel();
            BlockPos at = h.absolutePos(INSIDE);
            var source = level.getServer().createCommandSourceStack().withSuppressedOutput();
            // without the level a survival player has, the command is refused and nothing is placed
            level.getServer().getCommands().performPrefixedCommand(source.withPermission(0), "setblock " + at.getX() + " " + at.getY() + " " + at.getZ() + " minecraft:fire");
            if (portal(h) != 0 || fire(h, INSIDE)) h.fail("a command without permission placed something");
            level.getServer().getCommands().performPrefixedCommand(source.withPermission(2), "setblock " + at.getX() + " " + at.getY() + " " + at.getZ() + " minecraft:fire");
            if (portal(h) != 6) h.fail("a staff /setblock of fire opened " + portal(h) + " of 6");
        });
        h.runAtTickTime(6, () -> {
            // a tick later the command's place counts for nothing: the world's fire in a new frame opens no portal
            frame(h);
            h.getLevel().setBlockAndUpdate(h.absolutePos(INSIDE), Blocks.FIRE.defaultBlockState());
            if (portal(h) != 0) h.fail("a fire placed by the world after a command opened the portal");
            end(h, () -> {});
            h.succeed();
        });
    }

    @GameTest(template = FLOOR, batch = "camafy_ticket_existing", timeoutTicks = 100)
    public static void aLitPortalStaysLitThroughNeighbourUpdates(GameTestHelper h) {
        if (!start(h, TICKET, 100, () -> {})) return;
        ServerLevel level = h.getLevel();
        BlockState portal = Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, Direction.Axis.X);
        for (int dx = 1; dx <= 2; dx++) {
            for (int dy = 1; dy <= 3; dy++) level.setBlock(h.absolutePos(FRAME.offset(dx, dy, 0)), portal, 18);
        }
        h.runAtTickTime(3, () -> {
            // a block put against the portal and taken away, updates sent to every portal block, a fire lit before it
            h.setBlock(INSIDE.south(), Blocks.STONE);
            h.setBlock(INSIDE.south(), Blocks.AIR);
            for (int dx = 1; dx <= 2; dx++) {
                for (int dy = 1; dy <= 3; dy++) {
                    BlockPos at = h.absolutePos(FRAME.offset(dx, dy, 0));
                    level.updateNeighborsAt(at, Blocks.NETHER_PORTAL);
                    level.blockUpdated(at, Blocks.NETHER_PORTAL);
                    level.getBlockState(at).updateNeighbourShapes(level, at, 3);
                }
            }
            h.setBlock(FRAME.offset(1, 0, 1), Blocks.OBSIDIAN);
            level.setBlockAndUpdate(h.absolutePos(FRAME.offset(1, 1, 1)), Blocks.FIRE.defaultBlockState());
        });
        h.runAtTickTime(30, () -> {
            if (portal(h) != 6) h.fail("a lit portal lost blocks: " + portal(h) + " of 6");
            end(h, () -> {});
            h.succeed();
        });
    }
}
