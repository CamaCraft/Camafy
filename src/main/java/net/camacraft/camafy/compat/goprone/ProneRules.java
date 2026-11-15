package net.camacraft.camafy.compat.goprone;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.minigame.MatchPolicies;
import net.camacraft.camafy.minigame.MechanicGates;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.lang.reflect.Method;

/**
 * Go Prone under a host's rules: a player can be refused lying down ({@code goprone:prone} through
 * {@link MatchPolicies#mayUse}). Go Prone's client lies the player down at once and tells the server, and both keep the
 * state in the player's {@code PlayerProneData}; so the refusal is held on both sides. Camafy's hook in
 * {@code PlayerProneData.setProne} turns a request to lie down into one to stand while the player is refused (on the
 * server by the host's answer, on the client by what the server told it through {@link MechanicGates}), so the pose
 * never differs between the two. When a refusal begins, a player who is lying down is stood up on the server (twice a
 * second for those who are refused) and on their client the moment it hears of it, its toggle key let go as well. A
 * player under a low ceiling stays crawling where vanilla would keep them so.
 *
 * <p>Switch: {@code -Dcamafy.goProneRules=false}. With Go Prone missing, or changed so its capability or its prone
 * data are not where this was written to find them, one log line and nothing else.
 *
 * @since 0.1.95
 */
public final class ProneRules {
    public static final ResourceLocation PRONE = new ResourceLocation("goprone", "prone");
    private static final boolean SWITCHED_ON = !"false".equals(System.getProperty("camafy.goProneRules"));
    private static final int LOOK_TICKS = 10;

    private static boolean looked, works;
    private static Capability<?> capability;
    private static Method shouldBeProne, setProne;

    private ProneRules() {}

    /** Called once from Camafy's mod constructor. */
    public static void init(IEventBus forge) {
        if (!SWITCHED_ON || !ModPresence.isLoaded("goprone")) return;
        MechanicGates.clientDecides(PRONE);
        forge.addListener(ProneRules::onServerTick);
        if (FMLEnvironment.dist.isClient()) net.camacraft.camafy.client.compat.goprone.ProneClient.init();
    }

    /** Whether a request of this player to lie down is refused: asked by Camafy's hook in Go Prone's {@code setProne}. */
    public static boolean refused(@Nullable Player player) {
        if (!SWITCHED_ON || player == null) return false;
        if (player.level().isClientSide()) return MechanicGates.refusedHere(PRONE);
        return player instanceof ServerPlayer p && !MatchPolicies.mayUse(p, PRONE);
    }

    private static boolean look() {
        if (looked) return works;
        looked = true;
        try {
            Class<?> provider = Class.forName("alpvax.mc.goprone.forge.ProneDataCapabilityProvider");
            capability = (Capability<?>) provider.getField("CAPABILITY").get(null);
            Class<?> data = Class.forName("alpvax.mc.goprone.PlayerProneData");
            shouldBeProne = data.getMethod("shouldBeProne");
            setProne = data.getMethod("setProne", boolean.class);
            works = capability != null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            works = false;
            Camafy.LOGGER.warn("[Camafy] Go Prone is not the version its match rules were written for ({}): prone can't be refused by a host", e.toString());
        }
        return works;
    }

    /** Stands the player up if their prone data says they lie down; true when they were. */
    public static boolean standUp(Player player) {
        if (!look()) return false;
        Object data = player.getCapability(capability).resolve().orElse(null);
        if (data == null) return false;
        try {
            if (!(Boolean) shouldBeProne.invoke(data)) return false;
            setProne.invoke(data, false);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** Whether the player lies down as Go Prone has it (false without Go Prone), for tests and for a look from outside. */
    public static boolean prone(Player player) {
        if (!look()) return false;
        Object data = player.getCapability(capability).resolve().orElse(null);
        try {
            return data != null && (Boolean) shouldBeProne.invoke(data);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    private static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !MatchPolicies.any()) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.getTickCount() % LOOK_TICKS != 0) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!MatchPolicies.mayUse(player, PRONE)) standUp(player);
        }
    }
}
