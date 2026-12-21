package net.camacraft.camafy.client.compat.vbbundle;

import com.mojang.logging.LogUtils;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Vanilla Backport 1.2's bundle tooltips (the 1.21.2 bundle: scroll over a bundle to pick the item it gives out) tell the
 * server "nothing selected" for a bundle the cursor has left. The library under it (Platform 1.4) raises that "stopped
 * hovering" for <em>every</em> slot of an open menu that is not under the cursor, on every frame, where the game it
 * copies raises it once, for the slot the cursor has just left. So each bundle shown in a menu and not pointed at made
 * the client send one packet a frame: at 240 frames a second a chest holding five bundles is 1,200 packets a second,
 * and the creative menu's page of bundles (seventeen colours, the hotbar's own) several thousand, past the server's
 * {@code rate-limit}, which kicks the player ("exceeding the packet rate limit") while they scroll the creative menu.
 * It also wrote a {@code SelectedItem} tag into every empty bundle on screen, the creative menu's too.
 * <p>
 * With the patch {@code vanilla_backport_bundle_packets} (0.1.158) the "nothing selected" is sent only for a bundle that
 * has an item selected (what the game does: a bundle the player scrolled on, then left), so the packet goes once, when
 * the cursor leaves it. Asked by {@code mixin.client.vbbundle.BundleUnselectOnceMixin} at the head of Vanilla Backport's
 * {@code BundleMouseActions.unselectedBundleItem}; the selection is read with Vanilla Backport's own
 * {@code BundleFeatures.getSelectedItem}, through a method handle. Anything unexpected leaves Vanilla Backport as shipped.
 */
public final class BundleHoverPackets {
    private static final Logger LOGGER = LogUtils.getLogger();
    @Nullable
    private static MethodHandle getSelectedItem;
    private static boolean looked;
    private static final AtomicLong SKIPPED = new AtomicLong();

    private BundleHoverPackets() {}

    /** Whether Vanilla Backport's "nothing selected" for this bundle would change nothing (so it is not sent). */
    public static boolean nothingSelected(ItemStack stack) {
        if (!Patches.isOn("vanilla_backport_bundle_packets")) return false;
        MethodHandle h = handle();
        if (h == null) return false;
        try {
            if ((int) h.invokeExact(stack) >= 0) return false;
            SKIPPED.incrementAndGet();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** How many "nothing selected" packets were not sent this session (for the pack harness's count). */
    public static long skipped() {
        return SKIPPED.get();
    }

    @Nullable
    private static synchronized MethodHandle handle() {
        if (looked) return getSelectedItem;
        looked = true;
        try {
            Class<?> features = Class.forName("com.blackgear.vanillabackport.common.api.modules.bundle_ui.BundleFeatures");
            getSelectedItem = MethodHandles.publicLookup().findStatic(features, "getSelectedItem", MethodType.methodType(int.class, ItemStack.class));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LOGGER.warn("[Camafy] Vanilla Backport's bundle selection is not where 1.2 keeps it; its bundle packets are left as they are: {}", e.toString());
            getSelectedItem = null;
        }
        return getSelectedItem;
    }
}
