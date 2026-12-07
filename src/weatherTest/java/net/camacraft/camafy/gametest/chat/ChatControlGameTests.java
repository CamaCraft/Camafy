package net.camacraft.camafy.gametest.chat;

import com.mojang.authlib.GameProfile;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.chat.ChatControl;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Camafy 0.1.143's chat control ({@link ChatControl}, patch {@code chat_control}): chat off until turned on and for a
 * time, slow mode, staff passing through both, durations as staff type them, and Forge's chat event refused while chat
 * is off. The state is global: every test puts it back, in its own batch.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class ChatControlGameTests {
    private static final String FLOOR = "weather_floor";

    private static FakePlayer fake(ServerLevel level, String name) {
        FakePlayer p = FakePlayerFactory.get(level, new GameProfile(
                UUID.nameUUIDFromBytes(("camafy-chatcontrol-" + name).getBytes(StandardCharsets.UTF_8)), "cc_" + name));
        p.setPos(0, 100, 0);
        return p;
    }

    @GameTest(template = FLOOR, batch = "camafy_chat_control_off")
    public static void chatOffRefusesPlayersUntilTurnedOn(GameTestHelper helper) {
        FakePlayer p = fake(helper.getLevel(), "player");
        try {
            ChatControl.reset();
            helper.assertTrue(ChatControl.refusal(p, 1_000, true) == null, "chat is on at first");
            ChatControl.turnOff(null, 0, "raid", 1_000);
            Component why = ChatControl.refusal(p, 500_000_000L, true);
            helper.assertTrue(why != null && why.getString().contains("Chat is off") && why.getString().contains("raid"),
                    "off until turned on refuses, with the reason: " + (why == null ? "null" : why.getString()));
            ChatControl.expire(null, Long.MAX_VALUE - 1);
            helper.assertTrue(ChatControl.isOff(Long.MAX_VALUE - 1), "an off without a time never runs out");
            ChatControl.turnOn(null);
            helper.assertTrue(ChatControl.refusal(p, 500_000_000L, true) == null, "on again: the player chats");
            helper.succeed();
        } finally {
            ChatControl.reset();
        }
    }

    @GameTest(template = FLOOR, batch = "camafy_chat_control_timed")
    public static void aTimedOffComesBackByItself(GameTestHelper helper) {
        FakePlayer p = fake(helper.getLevel(), "timed");
        try {
            ChatControl.reset();
            ChatControl.turnOff(null, 60_000, "", 10_000);
            Component why = ChatControl.refusal(p, 10_000 + 59_000, true);
            helper.assertTrue(why != null && why.getString().contains("comes back in 1 s"), "a second left: " + (why == null ? "null" : why.getString()));
            ChatControl.expire(null, 10_000 + 59_999);
            helper.assertTrue(ChatControl.offUntil() != 0, "not yet back a millisecond early");
            ChatControl.expire(null, 10_000 + 60_000);
            helper.assertTrue(ChatControl.offUntil() == 0 && !ChatControl.isOff(70_001), "back on when the time ran out");
            helper.assertTrue(ChatControl.refusal(p, 70_001, true) == null, "the player chats again");
            helper.succeed();
        } finally {
            ChatControl.reset();
        }
    }

    @GameTest(template = FLOOR, batch = "camafy_chat_control_slow")
    public static void slowModeLetsOneMessagePerSpan(GameTestHelper helper) {
        FakePlayer a = fake(helper.getLevel(), "slow_a"), b = fake(helper.getLevel(), "slow_b");
        try {
            ChatControl.reset();
            ChatControl.setSlow(null, 10);
            helper.assertTrue(ChatControl.refusal(a, 100_000, true) == null, "the first message goes");
            Component why = ChatControl.refusal(a, 104_000, true);
            helper.assertTrue(why != null && why.getString().contains("wait 6 s"), "four seconds later: " + (why == null ? "null" : why.getString()));
            helper.assertTrue(ChatControl.refusal(b, 104_000, true) == null, "another player is not held by the first one's message");
            helper.assertTrue(ChatControl.refusal(a, 110_000, true) == null, "ten seconds after: the next message goes");
            helper.assertTrue(ChatControl.refusal(a, 111_000, false) != null, "a refused try does not count as sent");
            helper.assertTrue(ChatControl.refusal(a, 120_000, false) == null && ChatControl.refusal(a, 120_000, false) == null,
                    "a check that doesn't count leaves the next one free");
            ChatControl.setSlow(null, 0);
            helper.assertTrue(ChatControl.refusal(a, 120_001, true) == null && ChatControl.refusal(a, 120_002, true) == null, "slow mode off");
            helper.succeed();
        } finally {
            ChatControl.reset();
        }
    }

    @GameTest(template = FLOOR, batch = "camafy_chat_control_staff")
    public static void staffChatThroughOffAndSlow(GameTestHelper helper) {
        FakePlayer staff = fake(helper.getLevel(), "staff");
        MinecraftServer server = helper.getLevel().getServer();
        boolean wasOp = server.getPlayerList().isOp(staff.getGameProfile());
        try {
            ChatControl.reset();
            // PlayerList.op gives the gametest server's operator level, which is 0 there: the entry is written with level 2
            server.getPlayerList().getOps().add(new ServerOpListEntry(staff.getGameProfile(), 2, false));
            helper.assertTrue(staff.hasPermissions(2), "the staff member is an operator of level 2");
            ChatControl.turnOff(null, 0, "", 1_000);
            ChatControl.setSlow(null, 30);
            helper.assertTrue(ChatControl.refusal(staff, 2_000, true) == null, "an operator chats while chat is off");
            helper.assertTrue(ChatControl.refusal(staff, 2_001, true) == null, "and isn't slowed");
            helper.succeed();
        } finally {
            if (!wasOp) server.getPlayerList().getOps().remove(staff.getGameProfile());
            ChatControl.reset();
        }
    }

    @GameTest(template = FLOOR, batch = "camafy_chat_control_event")
    public static void theChatEventIsRefusedWhileChatIsOff(GameTestHelper helper) {
        FakePlayer p = fake(helper.getLevel(), "event");
        try {
            ChatControl.reset();
            ServerChatEvent open = new ServerChatEvent(p, "hello", Component.literal("hello"));
            MinecraftForge.EVENT_BUS.post(open);
            helper.assertTrue(!open.isCanceled(), "chat on: the event goes through");
            ChatControl.turnOff(null, 0, "", net.minecraft.Util.getMillis());
            ServerChatEvent shut = new ServerChatEvent(p, "hello again", Component.literal("hello again"));
            MinecraftForge.EVENT_BUS.post(shut);
            helper.assertTrue(shut.isCanceled(), "chat off: Forge's chat event is refused (the patch chat_control is on in dev runs)");
            helper.succeed();
        } finally {
            ChatControl.reset();
        }
    }

    /** A fake player who keeps every system message sent to it (the announcements and the command's answers). */
    private static final class Listener extends FakePlayer {
        final List<String> got = new ArrayList<>();

        Listener(ServerLevel level, String name) {
            super(level, new GameProfile(UUID.nameUUIDFromBytes(("camafy-chatcontrol-" + name).getBytes(StandardCharsets.UTF_8)), "cc_" + name));
            setPos(0, 100, 0);
        }

        @Override
        public void sendSystemMessage(Component message, boolean overlay) {
            // an announcement's colour codes are in the text itself
            got.add(net.minecraft.ChatFormatting.stripFormatting(message.getString()));
        }
    }

    /**
     * 0.1.144: each /chat command gives the operator who typed it one message. Off, on and slow mode are announced to
     * every player of the server, the operator among them, so the command's own answer is left out for them (before,
     * "Chat is back on." came with "Chat is on again."); a command that announces nothing ("/chat on" while chat is on,
     * a slow mode already set) answers once; "/chat clear" answers once. The operator is put into the server's player
     * list for the test (announcements go to that list) and taken out again.
     */
    @GameTest(template = FLOOR, batch = "camafy_chat_control_once")
    public static void eachCommandGivesItsSenderOneMessage(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Listener staff = new Listener(helper.getLevel(), "once");
        boolean wasOp = server.getPlayerList().isOp(staff.getGameProfile());
        try {
            ChatControl.reset();
            server.getPlayerList().getOps().add(new ServerOpListEntry(staff.getGameProfile(), 2, false));
            online(server).add(staff);
            CommandSourceStack source = staff.createCommandSourceStack();
            helper.assertTrue(ChatControl.seesAnnouncements(source), "an operator online here sees the announcements");
            String[][] steps = {
                    {"chat off 5m too loud", "Chat is off for 5 min. too loud"},
                    {"chat on", "Chat is back on."},
                    {"chat on", "Chat was on."},
                    {"chat off", "Chat is off."},
                    {"chat on", "Chat is back on."},
                    {"chat slow 5", "Slow mode: one message every 5 s."},
                    {"chat slow 5", "Slow mode: one message every 5 s per player."},
                    {"chat slow off", "Slow mode is off."},
                    {"chat clear", "Cleared the chat of 0 players."},
            };
            for (String[] step : steps) {
                staff.got.clear();
                server.getCommands().performPrefixedCommand(source, step[0]);
                helper.assertTrue(staff.got.size() == 1 && staff.got.get(0).equals(step[1]),
                        "/" + step[0] + " gives its sender one message \"" + step[1] + "\": " + staff.got);
            }
            helper.succeed();
        } finally {
            online(server).remove(staff);
            if (!wasOp) server.getPlayerList().getOps().remove(staff.getGameProfile());
            ChatControl.reset();
        }
    }

    /** The server's own list of online players ({@code getPlayers()} hands out a view that can't be changed). */
    @SuppressWarnings("unchecked")
    private static List<net.minecraft.server.level.ServerPlayer> online(MinecraftServer server) {
        try {
            return (List<net.minecraft.server.level.ServerPlayer>) net.minecraftforge.fml.util.ObfuscationReflectionHelper
                    .findField(net.minecraft.server.players.PlayerList.class, "f_11196_").get(server.getPlayerList());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 0.1.144: a sender who sees no announcement (RCON, a command block) is answered once, by the command. */
    @GameTest(template = FLOOR, batch = "camafy_chat_control_remote")
    public static void aRemoteSenderIsAnsweredOnce(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        List<String> got = new ArrayList<>();
        CommandSource sink = new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                got.add(message.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        CommandSourceStack source = new CommandSourceStack(sink, Vec3.ZERO, Vec2.ZERO, helper.getLevel(), 4, "remote", Component.literal("remote"), server, null);
        try {
            ChatControl.reset();
            helper.assertTrue(!ChatControl.seesAnnouncements(source), "a remote sender sees no announcement");
            String[][] steps = {
                    {"chat off", "Player chat is off until /chat on. Staff with camafy.chat.bypass still chat."},
                    {"chat on", "Chat is on again."},
                    {"chat slow 3", "Slow mode: one message every 3 s per player."},
                    {"chat slow 0", "Slow mode is off."},
            };
            for (String[] step : steps) {
                got.clear();
                server.getCommands().performPrefixedCommand(source, step[0]);
                helper.assertTrue(got.size() == 1 && got.get(0).equals(step[1]), "/" + step[0] + " answers a remote sender once: " + got);
            }
            helper.succeed();
        } finally {
            ChatControl.reset();
        }
    }

    @GameTest(template = FLOOR, batch = "camafy_chat_control_durations")
    public static void durationsReadAsStaffTypeThem(GameTestHelper helper) {
        check(helper, "30s", 30_000);
        check(helper, "5m", 300_000);
        check(helper, "5", 300_000);
        check(helper, "1h30m", 5_400_000);
        check(helper, "2d", 172_800_000L);
        check(helper, "1H", 3_600_000);
        check(helper, "abc", -1);
        check(helper, "5x", -1);
        check(helper, "m5", -1);
        check(helper, "", -1);
        helper.assertTrue(ChatControl.describe(252_000).equals("4 min 12 s"), "describe: " + ChatControl.describe(252_000));
        helper.assertTrue(ChatControl.describe(5_400_000).equals("1 h 30 min"), "describe: " + ChatControl.describe(5_400_000));
        helper.succeed();
    }

    private static void check(GameTestHelper helper, String raw, long want) {
        long got = ChatControl.parseDuration(raw);
        helper.assertTrue(got == want, "\"" + raw + "\" reads as " + got + ", want " + want);
    }
}
