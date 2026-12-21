package net.camacraft.camafy.client.restraint;

import net.camacraft.camafy.compat.gravity.Gravity;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.physics.Impulses;
import net.camacraft.camafy.physics.PhysicsAspect;
import net.camacraft.camafy.physics.PhysicsOwnership;
import net.camacraft.camafy.restraint.BoundPlayers;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * The client's side of {@link BoundPlayers} (0.1.158): on the bound player's own client the hand keys do nothing (the
 * use key only with an item of {@code #camafy:bound_usable} in a hand, a lock pick in the pack), the
 * first-person hands are hidden, sprinting stops, and a chain pulls them toward whoever leads them; every client draws
 * the chains ({@link BoundChain}) and the bound pose ({@link BoundPose}, from the player model's mixin). Nothing runs
 * while nobody is bound. Render thread.
 */
public final class ClientBoundPlayers {
    /** The fastest a chain draws its player along, blocks a tick (20 m/s). */
    static final double MAX_PULL = 1.0;
    /** How hard a chain past its length pulls: blocks a tick toward the holder for each block it is stretched. */
    static final double PULL_PER_BLOCK = 0.5;
    /** Further than this the holder has teleported or the chain broke: no pull (the server lets go). */
    static final double TOO_FAR = 48.0;

    private ClientBoundPlayers() {}

    public static void init(IEventBus forge) {
        forge.addListener(EventPriority.HIGHEST, false, TickEvent.ClientTickEvent.class, ClientBoundPlayers::onClientTick);
        forge.addListener(EventPriority.HIGHEST, false, InputEvent.InteractionKeyMappingTriggered.class, e -> {
            if (BoundPlayers.anyOnClient() && localBinding() != null) {
                e.setSwingHand(false);
                LocalPlayer p = Minecraft.getInstance().player;
                // an item of #camafy:bound_usable (a lock pick) may still be used, without a swing
                if (!(e.isUseItem() && p != null && p.getItemInHand(e.getHand()).is(BoundPlayers.USABLE))) e.setCanceled(true);
            }
        });
        forge.addListener(EventPriority.HIGH, false, RenderHandEvent.class, e -> {
            if (BoundPlayers.anyOnClient() && localBinding() != null) e.setCanceled(true);
        });
        forge.addListener((RenderLevelStageEvent e) -> {
            if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES && BoundPlayers.anyOnClient()) {
                BoundChain.render(e.getPoseStack(), e.getCamera().getPosition(), e.getPartialTick());
            }
        });
        forge.addListener((ClientPlayerNetworkEvent.LoggingIn e) -> BoundPlayers.clearClient());
        forge.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> BoundPlayers.clearClient());
    }

    /** The local player's binding, or null. */
    static BoundPlayers.Binding localBinding() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p == null ? null : BoundPlayers.of(p);
    }

    private static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.START || !BoundPlayers.anyOnClient()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) return;
        BoundPlayers.Binding b = BoundPlayers.of(player);
        if (b == null) return;
        // the hands: before the game reads its keys this tick (Better Combat's attacks start from these presses too)
        Options o = mc.options;
        drain(o.keyAttack);
        if (!player.getMainHandItem().is(BoundPlayers.USABLE) && !player.getOffhandItem().is(BoundPlayers.USABLE)) drain(o.keyUse);
        drain(o.keyPickItem);
        drain(o.keyDrop);
        drain(o.keySwapOffhand);
        if (!b.may(BoundPlayers.MAY_SPRINT) && player.isSprinting()) player.setSprinting(false);
        if (b.led() && !mc.isPaused()) pull(player, b);
    }

    private static void drain(KeyMapping key) {
        while (key.consumeClick()) {
            // every press of the tick is thrown away
        }
        key.setDown(false);
    }

    /**
     * Past the chain's length the player is drawn toward the holder: whatever of their velocity goes along the chain
     * is raised to half a block a tick for each block it is stretched (at most {@link #MAX_PULL}), sideways motion kept,
     * as a lead draws a mob; a step in the way is hopped onto. Level ground only pulls level (a chain doesn't lift a
     * body); under a turned gravity it pulls straight at the holder.
     */
    static void pull(LocalPlayer player, BoundPlayers.Binding b) {
        Entity holder = BoundPlayers.holder(player, b);
        if (holder == null || !holder.isAlive() || holder.level() != player.level()) return;
        if (player.isPassenger() || player.isSpectator() || player.getAbilities().flying || player.isSleeping()) return;
        if (PhysicsOwnership.claimedByOther(player, PhysicsAspect.MOTION, BoundPlayers.OWNER)) return;
        Vec3 me = Ships.toWorld(player.level(), player.position());
        Vec3 at = Ships.toWorld(player.level(), holder.position());
        boolean normal = Gravity.isNormal(player);
        Vec3 d = at.subtract(me);
        Vec3 along = normal ? new Vec3(d.x, 0.0, d.z) : d;
        double dist = along.length();
        if (dist <= b.length() || dist < 1.0e-4 || d.length() > TOO_FAR) return;
        Vec3 n = along.scale(1.0 / dist);
        double toward = Gravity.getWorldVelocity(player).dot(n);
        double want = Math.min(MAX_PULL, (dist - b.length()) * PULL_PER_BLOCK);
        if (toward < want) Impulses.add(player, n.scale(want - toward));
        if (normal && player.onGround() && player.horizontalCollision && dist - b.length() > 0.25 && at.y > me.y - 0.5) {
            player.jumpFromGround();
        }
    }
}
