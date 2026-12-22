package net.camacraft.camafy.client.compat.jei.start;

import com.mojang.logging.LogUtils;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.slf4j.Logger;

import java.util.function.BooleanSupplier;

/**
 * JEI starts beside the game instead of stopping it (patch {@code jei_background_start}).
 *
 * <p>JEI reads every item, recipe and tooltip when the player joins, on the game's thread: in a big pack the loading
 * screen stands still for a quarter of a minute. Here the player is in the world meanwhile. JEI's start runs on a thread
 * of its own, but never at the same time as the game: it gets a turn at the end of each frame, and while the graphics
 * card finishes one, and stands still for the rest ({@link LockStep}). So the start does what it always did, in the same
 * order and with nothing changing under it, which a start on a free-running thread can't say (one that was tried lost
 * recipes without a word).</p>
 *
 * <p>The start waits for the server's rules ({@link ServerRules}). Leaving the server, a reload or new recipes end it at
 * its next checkpoint, and JEI's own stop cleans up after it. From the moment JEI's screens exist until its runtime is
 * handed out it keeps its turn, so the game never sees half of JEI. If it fails, JEI starts on the game's thread as it
 * does without this.</p>
 */
public final class JeiBeside {
    /** JEI's starter, as its mixin shows it. */
    public interface Starter {
        void camafy$startNow();

        /** Cleans up after a start that didn't finish. */
        void camafy$dropStarted();
    }

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final boolean TRACE = Boolean.getBoolean("camafy.jeiBesideTrace");
    private static final long MS = 1_000_000L;
    private static final Component LOADING = Component.translatable("camafy.jei.loading");

    private static boolean enabled;
    /** The frame hooks are in place (another mod may have replaced the game's frame): without them nothing would run. */
    private static boolean framesSeen;
    private static boolean onTheSpot;

    private static Starter waiting;
    private static long askedAt;
    private static Starter starting;
    private static LockStep work;
    private static volatile Thread worker;
    private static long lastGap;
    private static long inSwap;

    private JeiBeside() {
    }

    public static void init(IEventBus forgeBus) {
        forgeBus.addListener(EventPriority.HIGHEST, (ClientPlayerNetworkEvent.LoggingIn event) -> ServerRules.login());
        enabled = Patches.isOn("jei_background_start") && !"false".equals(System.getProperty("camafy.jeiBackgroundStart"));
        if (enabled) forgeBus.addListener((ScreenEvent.Render.Post event) -> say(event));
    }

    /** Whether JEI is starting, or about to. */
    public static boolean starting() {
        return waiting != null || work != null;
    }

    // ---- JEI's starter ----------------------------------------------------------------------------------------------

    /** JEI is told to start; true when it is taken over from here. */
    public static boolean take(Starter starter) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!enabled || !framesSeen || onTheSpot || onWorker() || !minecraft.isSameThread() || minecraft.level == null) return false;
        end();
        waiting = starter;
        askedAt = System.nanoTime();
        return true;
    }

    /** JEI is told to stop; true when a start was under way and has to be cleaned up. */
    public static boolean stopped() {
        return !onWorker() && Minecraft.getInstance().isSameThread() && end();
    }

    private static boolean end() {
        waiting = null;
        LockStep w = work;
        if (w == null) return false;
        if (!w.abort(10_000)) LOGGER.warn("JEI's start did not stop when it was told to; it ends at its next checkpoint");
        work = null;
        worker = null;
        starting = null;
        LOGGER.info("JEI's start beside the game was ended before it was done");
        return true;
    }

    // ---- the frame --------------------------------------------------------------------------------------------------

    /** The game thread is about to wait for the graphics card: JEI's turn until that is over. */
    public static void beforeSwap() {
        LockStep w = work;
        inSwap = 0;
        if (w == null || w.done() || !inWorld()) return;
        inSwap = System.nanoTime();
        w.open();
    }

    public static void afterSwap() {
        LockStep w = work;
        if (w == null || inSwap == 0) return;
        w.close(System.nanoTime(), late(w));
        inSwap = System.nanoTime() - inSwap;
    }

    /** The end of a frame: JEI's turn. */
    public static void frameDone(Minecraft minecraft) {
        framesSeen = true;
        if (waiting != null && inWorld() && ServerRules.settled(askedAt)) begin();
        LockStep w = work;
        if (w == null) return;
        if (w.done()) {
            finish(w);
            return;
        }
        long now = System.nanoTime();
        if (inWorld()) {
            long frame = now - lastGap;
            long turn = turn(minecraft, frame) - inSwap;
            // the time a frame rate limit would sleep through anyway
            int limit = minecraft.getWindow().getFramerateLimit();
            if (limit > 0 && limit < 260) turn = Math.max(turn, 1_000_000_000L / limit - frame - MS);
            if (turn > 0) {
                w.open();
                w.close(now + turn, late(w));
            }
            if (w.done()) finish(w);
        }
        lastGap = System.nanoTime();
    }

    private static long turn(Minecraft minecraft, long frame) {
        if (minecraft.getOverlay() != null) return 40 * MS;
        Screen screen = minecraft.screen;
        if (screen == null) return Math.max(5 * MS, Math.min(20 * MS, frame * 3 / 5));
        if (screen instanceof ReceivingLevelScreen) return Math.max(8 * MS, Math.min(30 * MS, frame));
        // a mouse carrying an item has to follow the hand; a menu can stand a slower picture
        if (screen instanceof AbstractContainerScreen) return Math.max(8 * MS, Math.min(14 * MS, frame));
        return 25 * MS;
    }

    private static boolean inWorld() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.level != null;
    }

    private static void begin() {
        Starter starter = waiting;
        waiting = null;
        starting = starter;
        LockStep w = new LockStep("JEI start", starter::camafy$startNow);
        worker = w.worker();
        work = w;
        lastGap = System.nanoTime();
        LOGGER.info("JEI starts beside the game");
    }

    private static void finish(LockStep w) {
        Starter starter = starting;
        work = null;
        worker = null;
        starting = null;
        Throwable failure = w.failure();
        if (failure == null) {
            LOGGER.info("JEI started beside the game in {} s, {} s of them its own ({}; the game waited {} ms past a turn at most)",
                    String.format("%.1f", (System.nanoTime() - askedAt) / 1e9), String.format("%.1f", w.worked() / 1e9), w.describe(), w.longestHold() / MS);
            return;
        }
        LOGGER.error("JEI's start beside the game failed; it starts on the game's thread instead", failure);
        onTheSpot = true;
        try {
            starter.camafy$dropStarted();
            starter.camafy$startNow();
        } finally {
            onTheSpot = false;
        }
    }

    private static Runnable late(LockStep w) {
        if (!TRACE) return null;
        return () -> {
            StringBuilder where = new StringBuilder();
            StackTraceElement[] stack = w.worker().getStackTrace();
            for (int i = 0; i < Math.min(stack.length, 40); i++) where.append("\n    ").append(stack[i]);
            LOGGER.info("JEI's start is past its turn at{}", where);
        };
    }

    // ---- JEI's thread -----------------------------------------------------------------------------------------------

    public static boolean onWorker() {
        Thread w = worker;
        return w != null && Thread.currentThread() == w;
    }

    /** A place in JEI's start where the game can go on. Does nothing on any other thread. */
    public static void checkpoint() {
        if (onWorker()) step().checkpoint();
    }

    /** JEI's screens exist from here on: no frame until all of JEI does. */
    public static void hold() {
        if (onWorker()) step().hold();
    }

    /** Between these two JEI's start touches nothing but what it made itself. */
    public static void enterFree() {
        if (onWorker()) step().enterFree();
    }

    public static void exitFree() {
        if (onWorker()) step().exitFree();
    }

    /** The game's "work on tasks until": on JEI's thread the game does its tasks itself, and JEI waits. */
    public static void waitFor(BooleanSupplier done) {
        step().pauseUntil(done);
    }

    private static LockStep step() {
        LockStep w = work;
        if (w == null || w.worker() != Thread.currentThread()) throw new LockStep.Stopped();
        return w;
    }

    // ---- what the player sees ---------------------------------------------------------------------------------------

    private static void say(ScreenEvent.Render.Post event) {
        if (!starting() || !(event.getScreen() instanceof AbstractContainerScreen<?> screen)) return;
        // where JEI's list is going to be: right of the window, half way up
        var font = Minecraft.getInstance().font;
        int left = screen.getGuiLeft() + screen.getXSize() + 6, room = screen.width - left - 6;
        if (room < 40) return;
        var lines = font.split(LOADING, room);
        int y = (screen.height - lines.size() * font.lineHeight) / 2;
        for (var line : lines) {
            event.getGuiGraphics().drawString(font, line, left + (room - font.width(line)) / 2, y, 0xA0A0A0);
            y += font.lineHeight;
        }
    }
}
