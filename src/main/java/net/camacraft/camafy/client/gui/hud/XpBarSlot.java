package net.camacraft.camafy.client.gui.hud;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.ApiStatus;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The strip above the hotbar where vanilla draws the experience bar (and, on a horse, its jump
 * meter). Charge and progress bars belong there because players already read it as "a bar
 * filling up", but when every mod cancels the XP bar and draws its own, two at once draw over
 * each other. Mods {@link #claim claim} the slot here instead and Camafy draws one winner per
 * frame: the highest-priority claim that is {@link Claim#active() active}. On a tie the claim
 * that already held the slot keeps it (so two equal bars don't flicker), then the earliest claim.
 *
 * <p>While a claim is showing:
 * <ul>
 *   <li>vanilla's {@code EXPERIENCE_BAR} and {@code JUMP_BAR} overlays are cancelled at their Pre
 *       events. A cancelled Pre also skips that overlay's Post, so <b>another mod's Post listener on
 *       either overlay does not run that frame</b>. Anything drawn near the XP bar should be its own
 *       overlay (see {@link HudOverlays}) rather than a Post hook on vanilla's.</li>
 *   <li>the winner is drawn from the XP bar's Pre event, i.e. exactly where the XP bar sits in the
 *       overlay order, so overlays registered above the XP bar still draw on top of it.</li>
 * </ul>
 * With no active claim, or while the GUI is hidden (F1), the slot is left entirely to vanilla.
 *
 * <p>Render thread only, apart from {@link #claim}/{@link #release}, which are safe from mod setup.
 */
public final class XpBarSlot {
    /** Vanilla's XP bar is 182 x 5. */
    public static final int WIDTH = 182;
    public static final int HEIGHT = 5;

    private static final List<Entry> CLAIMS = new CopyOnWriteArrayList<>();

    /** The frame the winner below was picked for; each frame's GUI pass gets a new GuiGraphics. */
    private static GuiGraphics frame;
    @Nullable
    private static Entry frameWinner;
    @Nullable
    private static Entry lastWinner;
    private static boolean bootstrapped;

    private XpBarSlot() {}

    /** A bar that wants the slot. Both methods are called on the render thread. */
    public interface Claim {
        /** Whether the bar wants the slot this frame. Asked once per frame, before any drawing. */
        boolean active();

        /**
         * Draws the bar. {@code (x, y)} is the XP bar's top-left: {@code screenWidth / 2 - 91},
         * {@code screenHeight - 29}. The screen size is {@code graphics.guiWidth()/guiHeight()}.
         * {@code partialTick} is the overlay event's, the value the XP bar's Pre listeners always saw.
         */
        void render(GuiGraphics graphics, int x, int y, float partialTick);
    }

    /**
     * Claims the slot (or replaces this id's earlier claim, re-enabling it if it had failed).
     *
     * @param priority higher wins when several claims are active in the same frame
     */
    public static void claim(ResourceLocation id, int priority, Claim claim) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(claim, "claim");
        CLAIMS.removeIf(e -> e.id.equals(id));
        CLAIMS.add(new Entry(id, priority, claim));
        LogOnce.reset(logKey(id));
    }

    public static void release(ResourceLocation id) {
        CLAIMS.removeIf(e -> e.id.equals(id));
    }

    /** The claim drawn in the most recent frame, or null if the XP bar was vanilla's. */
    @Nullable
    public static ResourceLocation showing() {
        Entry winner = lastWinner;
        return winner == null ? null : winner.id;
    }

    /** The XP bar's left edge for a GUI-scaled screen width. */
    public static int x(int screenWidth) {
        return screenWidth / 2 - 91;
    }

    /** The XP bar's top edge for a GUI-scaled screen height (vanilla's {@code height - 32 + 3}). */
    public static int y(int screenHeight) {
        return screenHeight - 32 + 3;
    }

    /** Called once from {@code CamafyClient.init}. */
    @ApiStatus.Internal
    public static synchronized void bootstrap(IEventBus forgeBus) {
        if (bootstrapped) return;
        bootstrapped = true;
        // HIGH so a claimed slot is drawn even if a mod that hides the XP bar cancels it at NORMAL.
        forgeBus.addListener(EventPriority.HIGH, false, RenderGuiOverlayEvent.Pre.class, XpBarSlot::onOverlayPre);
    }

    private static void onOverlayPre(RenderGuiOverlayEvent.Pre event) {
        ResourceLocation overlay = event.getOverlay().id();
        boolean xpBar = overlay.equals(VanillaGuiOverlay.EXPERIENCE_BAR.id());
        if (!xpBar && !overlay.equals(VanillaGuiOverlay.JUMP_BAR.id())) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null) {
            lastWinner = null;
            return;
        }
        GuiGraphics graphics = event.getGuiGraphics();
        // JUMP_BAR comes one overlay before EXPERIENCE_BAR: pick once per frame so the two agree.
        if (graphics != frame) {
            frame = graphics;
            frameWinner = pickWinner();
            lastWinner = frameWinner;
        }
        Entry winner = frameWinner;
        if (winner == null) return;

        event.setCanceled(true);
        if (!xpBar) return;

        // The state vanilla sets up before drawing the XP bar; the overlays before it may have left
        // blending off or the shader tinted.
        if (mc.gui instanceof ForgeGui gui) gui.setupOverlayRenderState(true, false);
        int x = x(graphics.guiWidth());
        int y = y(graphics.guiHeight());
        float partialTick = event.getPartialTick();
        Throwable failure = RenderGuard.run(graphics, () -> winner.claim.render(graphics, x, y, partialTick));
        if (failure != null) disable(winner, "render", failure);
    }

    @Nullable
    private static Entry pickWinner() {
        Entry best = null;
        for (Entry entry : CLAIMS) {
            if (entry.disabled) continue;
            boolean active;
            try {
                active = entry.claim.active();
            } catch (RuntimeException | LinkageError e) {
                disable(entry, "active", e);
                continue;
            }
            if (!active) continue;
            if (best == null || entry.priority > best.priority
                    || (entry.priority == best.priority && entry == lastWinner && best != lastWinner)) {
                best = entry;
            }
        }
        return best;
    }

    private static void disable(Entry entry, String where, Throwable t) {
        entry.disabled = true;
        LogOnce.error(Camafy.LOGGER, logKey(entry.id),
                "XP bar claim '{}' threw in {}() and is disabled for this session", entry.id, where, t);
    }

    private static String logKey(ResourceLocation id) {
        return "camafy:xp_bar_slot/" + id;
    }

    private static final class Entry {
        final ResourceLocation id;
        final int priority;
        final Claim claim;
        volatile boolean disabled;

        Entry(ResourceLocation id, int priority, Claim claim) {
            this.id = id;
            this.priority = priority;
            this.claim = claim;
        }
    }
}
