package net.camacraft.camafy.client.protection;

import net.camacraft.camafy.protection.ProtectionNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.GenericDirtMessageScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * The client half of login protection (0.1.129): while a server running the patch {@code login_protection} says this
 * player is protected ({@link ProtectionNet.Start}), the game tells it when the player is in control. Once every
 * loading screen is gone (the game's receiving, progress, dirt and connecting screens, CamaCraft Networking's travel
 * screens) the first movement, jump, sneak, attack or use key sends {@link ProtectionNet.Input}; while also the chunk
 * under the player is built (what the game's own receiving screen waits for) it sends {@link ProtectionNet.Ready} once
 * a second, counted on client ticks, so a game that is frozen (a JEI rebuild holding the render thread) sends nothing.
 * It answers any server and does nothing until one asks; {@code -Dcamafy.loginProtectionClientSilent=true} keeps it
 * quiet (a test of a client that never reports).
 */
public final class LoginProtectionClient {
    private static final String TRAVEL_SCREEN = "net.camacraft.networking.client.staging.TravelScreen";
    private static int protection = -1;
    private static boolean inputSent;
    private static int sinceReady;

    private LoginProtectionClient() {}

    public static void init(IEventBus forge) {
        forge.addListener((TickEvent.ClientTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END && protection >= 0) tick(Minecraft.getInstance());
        });
        forge.addListener((ClientPlayerNetworkEvent.LoggingIn e) -> protection = -1);
        forge.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> protection = -1);
    }

    public static void onStart(int id) {
        protection = id;
        inputSent = false;
        sinceReady = 20; // the first report goes as soon as the world is drawn
    }

    public static void onEnd(int id) {
        if (id == protection) protection = -1;
    }

    /** The protection this game is reporting for, or -1 (for tests). */
    public static int current() {
        return protection;
    }

    private static void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.getConnection() == null) return;
        if (Boolean.getBoolean("camafy.loginProtectionClientSilent")) return;
        if (loading(mc.screen)) {
            sinceReady = 20;
            return;
        }
        if (!inputSent && mc.screen == null && pressed(mc.options)) {
            inputSent = true;
            ProtectionNet.NET.toServer(new ProtectionNet.Input(protection));
            return;
        }
        if (!worldDrawn(mc)) {
            sinceReady = 20;
            return;
        }
        if (++sinceReady >= 20) {
            sinceReady = 0;
            ProtectionNet.NET.toServer(new ProtectionNet.Ready(protection));
        }
    }

    private static boolean pressed(Options o) {
        return o.keyUp.isDown() || o.keyDown.isDown() || o.keyLeft.isDown() || o.keyRight.isDown() || o.keyJump.isDown()
                || o.keyShift.isDown() || o.keyAttack.isDown() || o.keyUse.isDown();
    }

    /** The chunk under the player built (or nothing to build there), the player alive. */
    private static boolean worldDrawn(Minecraft mc) {
        if (!mc.player.isAlive()) return false;
        BlockPos at = mc.player.blockPosition();
        return mc.player.isSpectator() || mc.level.isOutsideBuildHeight(at.getY()) || mc.levelRenderer.isChunkCompiled(at);
    }

    /** A screen that stands for the world while it loads. */
    public static boolean loading(Screen s) {
        if (s == null) return false;
        if (s instanceof ReceivingLevelScreen || s instanceof LevelLoadingScreen || s instanceof ProgressScreen
                || s instanceof GenericDirtMessageScreen || s instanceof ConnectScreen) {
            return true;
        }
        return s.getClass().getName().startsWith(TRAVEL_SCREEN);
    }
}
