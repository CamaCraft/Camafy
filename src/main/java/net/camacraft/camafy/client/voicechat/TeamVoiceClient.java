package net.camacraft.camafy.client.voicechat;

import com.mojang.blaze3d.platform.InputConstants;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.gui.hud.HudOverlays;
import net.camacraft.camafy.client.input.Keys;
import net.camacraft.camafy.compat.voicechat.TeamVoice;
import net.camacraft.camafy.compat.voicechat.VoiceNet;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The client half of team voice ({@link TeamVoice}): the team voice key, the mark it puts on Simple Voice Chat's
 * microphone packets, and the HUD mark. Starts only with Simple Voice Chat installed. Since 0.1.65.
 *
 * <ul>
 *   <li><b>The key</b> ({@code key.camafy.team_voice}, read through Camafy's {@link Keys}, so No Conflict's routing of
 *       it counts): held, team voice is on and the key opens the microphone as Simple Voice Chat's push to talk does
 *       ({@code mixin.client.voicechat.PttKeyHandlerTeamVoiceMixin}); with {@code voice.teamKeyToggles} a press switches
 *       team voice on or off and the microphone works as Simple Voice Chat's own settings say.</li>
 *   <li><b>The mark</b> ({@link #mark}, from {@code mixin.client.voicechat.MicThreadTeamVoiceMixin}): every microphone
 *       packet sent while team voice is on carries {@link TeamVoice#TEAM_MARK} in its sequence number, and so do the
 *       packets of the same burst after the key is let go (Simple Voice Chat's push to talk keeps sending a few frames,
 *       its deactivation delay) until Simple Voice Chat's own push to talk is pressed or the tail is over. Nothing is
 *       marked until the server said team voice runs there (a server without Camafy's plugin would hand a marked
 *       packet to everyone near), nor if the two mixins didn't apply.</li>
 *   <li><b>The HUD mark</b>: while team voice is on, the team's name in its colour at the bottom right
 *       ({@code voice.teamVoiceMark}).</li>
 * </ul>
 */
public final class TeamVoiceClient {
    public static final KeyMapping KEY = new KeyMapping("key.camafy.team_voice", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_J), "key.categories.voicechat");

    private static volatile VoiceNet.State state;
    /** Team voice on by the key right now (held, or toggled on). */
    private static volatile boolean teamOn;
    private static boolean toggled;
    private static boolean wasHeld;
    private static boolean sentMode;
    /** Simple Voice Chat's own push-to-talk key, as its key handler last answered (mic thread). */
    private static volatile boolean rawPtt;
    private static volatile Boolean hooksApplied;

    // mic thread only
    private static boolean burst;
    private static int tail;
    private static int tailMax = 7;

    /** Packets marked as team voice since the game started (for the harness). */
    public static final AtomicLong MARKED = new AtomicLong();
    /** Packets left unmarked since the game started. */
    public static final AtomicLong UNMARKED = new AtomicLong();

    private TeamVoiceClient() {}

    /** Called once from {@code CamafyClient.init}; does nothing without Simple Voice Chat. */
    public static void init(IEventBus forge, IEventBus mod) {
        if (!ModList.get().isLoaded("voicechat") || "false".equals(System.getProperty("camafy.teamVoice"))) return;
        if (!net.camacraft.camafy.patch.Patches.isOn("team_voice")) return; // 0.1.110: no key and no mark unless the patch is on
        VoiceNet.clientHandler = s -> state = s;
        mod.addListener((RegisterKeyMappingsEvent e) -> e.register(KEY));
        mod.addListener((RegisterGuiOverlaysEvent e) -> HudOverlays.top(e, "team_voice", (gui, g, partial, w, h) -> drawMark(g, w, h)));
        forge.addListener(TeamVoiceClient::onClientTick);
        forge.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            state = null;
            teamOn = false;
            toggled = false;
            sentMode = false;
        });
    }

    /** What the server last said, or null (no Camafy team voice on this server). */
    public static VoiceNet.State state() {
        return state;
    }

    /** Whether team voice runs on this server and the client's hooks into Simple Voice Chat applied. */
    public static boolean available() {
        VoiceNet.State s = state;
        return s != null && s.enabled() && hooksApplied();
    }

    /** Whether the key has team voice on right now. */
    public static boolean teamOn() {
        return teamOn;
    }

    /** Whether team voice is on for this player either way: the key, or {@code /teamvoice on}. */
    public static boolean teamVoiceShown() {
        VoiceNet.State s = state;
        return teamOn || (s != null && s.enabled() && s.commandTeam());
    }

    private static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        boolean on;
        boolean held = Keys.isHeldInGame(KEY);
        Keys.drainClicks(KEY);
        if (VoiceClientConfig.keyToggles()) {
            if (held && !wasHeld) toggled = !toggled; // the press, read from the key itself (No Conflict's routing counts)
            on = toggled;
        } else {
            toggled = false;
            on = held;
        }
        wasHeld = held;
        on &= available();
        if (on != teamOn || on != sentMode) {
            teamOn = on;
            VoiceNet.State s = state;
            if (s != null && s.enabled()) {
                VoiceNet.CHANNEL.toServer(new VoiceNet.Mode(on));
                sentMode = on;
            }
        }
    }

    /** Whether the key should open the microphone now (hold mode, team voice on, a team to talk to). Mic thread. */
    public static boolean opensMic() {
        VoiceNet.State s = state;
        return teamOn && !VoiceClientConfig.keyToggles() && s != null && s.hasTeam();
    }

    /** Simple Voice Chat's own push-to-talk answer, recorded by the key handler mixin. */
    public static void rawPtt(boolean down) {
        rawPtt = down;
    }

    /**
     * The sequence number for one microphone packet: with {@link TeamVoice#TEAM_MARK} while team voice is on, and for
     * the rest of that burst after it goes off until Simple Voice Chat's own push to talk is pressed or the tail ends.
     * Mic thread.
     */
    public static long mark(long sequence, boolean stopPacket) {
        boolean team;
        if (!available()) {
            team = false;
            burst = false;
        } else if (teamOn) {
            if (!burst) tailMax = deactivationFrames() + 2;
            team = true;
            burst = true;
            tail = 0;
        } else if (burst && !rawPtt && tail < tailMax) {
            team = true;
            tail++;
        } else {
            team = false;
            burst = false;
        }
        if (stopPacket) burst = false;
        (team ? MARKED : UNMARKED).incrementAndGet();
        return team ? sequence | TeamVoice.TEAM_MARK : sequence;
    }

    /** Simple Voice Chat's push-to-talk deactivation delay in 20 ms frames (its client config), 5 if unreadable. */
    private static int deactivationFrames() {
        try {
            Class<?> client = Class.forName("de.maxhenkel.voicechat.VoicechatClient");
            Object config = client.getField("CLIENT_CONFIG").get(null);
            Field f = config.getClass().getField("pttDeactivationDelay");
            Object entry = f.get(config);
            Method get = entry.getClass().getMethod("get");
            Object v = get.invoke(entry);
            if (v instanceof Integer i) return Math.max(0, Math.min(100, i));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // the default below
        }
        return 5;
    }

    /** Whether both mixins into Simple Voice Chat's client applied (checked once, by their merged handler names). */
    public static boolean hooksApplied() {
        Boolean known = hooksApplied;
        if (known != null) return known;
        boolean ok = hasHandler("de.maxhenkel.voicechat.voice.client.MicThread", "camafy$markAudio")
                && hasHandler("de.maxhenkel.voicechat.voice.client.PTTKeyHandler", "camafy$teamKeyTalks");
        if (!ok) Camafy.LOGGER.warn("[Camafy] team voice's hooks into Simple Voice Chat's client didn't apply: the team voice key"
                + " does nothing here (/teamvoice still works)");
        hooksApplied = ok;
        return ok;
    }

    private static boolean hasHandler(String className, String handler) {
        try {
            for (Method m : Class.forName(className).getDeclaredMethods()) {
                if (m.getName().contains(handler)) return true;
            }
        } catch (ClassNotFoundException | LinkageError ignored) {
            // no such class: not applied
        }
        return false;
    }

    private static void drawMark(GuiGraphics g, int width, int height) {
        if (!VoiceClientConfig.hudMark() || !teamVoiceShown()) return;
        VoiceNet.State s = state;
        if (s == null) return;
        Font font = Minecraft.getInstance().font;
        Component text = s.hasTeam()
                ? Component.literal("● Team: ").append(s.teamName())
                : Component.literal("● Team voice: no team");
        int colour = s.hasTeam() ? (s.colour() & 0xFFFFFF) : 0xAAAAAA;
        int w = font.width(text);
        int x = width - w - 8;
        int y = height - 36; // above the bottom-right corner, where FPS counters and subtitles sit
        g.fill(x - 4, y - 3, x + w + 4, y + font.lineHeight + 2, 0x90000000);
        g.fill(x - 4, y - 3, x - 2, y + font.lineHeight + 2, 0xFF000000 | colour);
        g.drawString(font, text, x, y, 0xFF000000 | colour, true);
    }
}
