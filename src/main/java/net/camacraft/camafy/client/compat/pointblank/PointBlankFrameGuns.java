package net.camacraft.camafy.client.compat.pointblank;

import net.camacraft.camafy.patch.Patches;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;

/**
 * Patch {@code pointblank_frame_guns} (0.1.152): a Point Blank gun or grenade goes into an item frame. Point Blank 2.2
 * cancels the use key whenever the player holds one of its guns or grenades (a right click is its aim), so the game never
 * reached the frame and a gun could not be put in one. A right click on an empty frame (a glow frame and a frame on a ship
 * as well) with such an item in the main hand is now the game's own entity interaction, sent to the server as any right
 * click on a frame is, and the use key goes no further: the server's frame takes the item as it takes any item (one of the
 * stack, its data with it: ammunition, attachments, skin), claims and match rules still decide on the server, nothing is
 * fired, and Point Blank never sees the click. A frame that already holds something is left to Point Blank (a right click
 * there aims, as before). Client only, no mixin; {@code -Dcamafy.pointBlankFrameGuns=false} switches it off while the game
 * runs.
 */
public final class PointBlankFrameGuns {
    public static final String PATCH = "pointblank_frame_guns";

    private PointBlankFrameGuns() {}

    /** Called once from {@code CamafyClient.init}; nothing without Point Blank 2.2. */
    public static void init(IEventBus forgeBus) {
        if (!ModList.get().isLoaded("pointblank")) return;
        String version = ModList.get().getModContainerById("pointblank").map(c -> c.getModInfo().getVersion().toString()).orElse("");
        if (!version.startsWith("2.2.")) return;
        forgeBus.addListener(EventPriority.HIGHEST, false, InputEvent.InteractionKeyMappingTriggered.class, PointBlankFrameGuns::onUse);
    }

    private static void onUse(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem() || event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!Patches.isOn(PATCH) || "false".equals(System.getProperty("camafy.pointBlankFrameGuns"))) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.gameMode == null || player.isSpectator()) return;
        if (!(mc.hitResult instanceof EntityHitResult hit) || !(hit.getEntity() instanceof ItemFrame frame)) return;
        if (!frame.getItem().isEmpty() || frame.isRemoved()) return;
        if (!isPointBlankItem(player.getMainHandItem())) return;
        if (!mc.level.getWorldBorder().isWithinBounds(frame.blockPosition())) return;
        InteractionResult result = mc.gameMode.interactAt(player, frame, hit, InteractionHand.MAIN_HAND);
        if (!result.consumesAction()) result = mc.gameMode.interact(player, frame, InteractionHand.MAIN_HAND);
        if (result.consumesAction() && result.shouldSwing()) player.swing(InteractionHand.MAIN_HAND);
        event.setSwingHand(false);
        event.setCanceled(true);
    }

    /** A Point Blank item whose right click Point Blank takes for itself: its guns and grenades (by their classes). */
    static boolean isPointBlankItem(ItemStack stack) {
        if (stack.isEmpty()) return false;
        String name = stack.getItem().getClass().getName();
        return name.equals("com.vicmatskiv.pointblank.item.GunItem") || name.equals("com.vicmatskiv.pointblank.item.ThrowableItem")
                || name.startsWith("com.vicmatskiv.pointblank.item.") && (name.endsWith("GunItem") || name.endsWith("ThrowableItem"));
    }
}
