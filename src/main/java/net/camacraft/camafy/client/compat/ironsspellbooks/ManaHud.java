package net.camacraft.camafy.client.compat.ironsspellbooks;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.gui.hud.HudBar;
import net.camacraft.camafy.client.gui.hud.HudOverlays;
import net.camacraft.camafy.client.gui.hud.XpBarSlot;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import org.joml.Matrix4f;

/**
 * Iron's Spells 'n Spellbooks' mana, drawn in the pack's look (patch {@code irons_mana_hud}; client option
 * {@code [manaHud]} in {@code camafy-client.toml}). Iron's draws a 98-pixel textured bar with a number, anchored by its
 * own settings, which sits on nothing else of the HUD; this draws one of:
 * <ul>
 *   <li>{@code ORBS} (the default): ten mana orbs (each a tenth of the most mana) in the right-hand column above the
 *   hunger row and Thirst Was Taken's thirst row, stacked through Forge's {@code rightHeight} as those are, so air
 *   bubbles go above it; a partly full orb is a half orb as the game's half hunger ({@code orbFill = HALVES}) or
 *   filled to its level inside its round outline ({@code LEVEL});</li>
 *   <li>{@code RING}: a thin arc on the left of the crosshair, filling upwards;</li>
 *   <li>{@code BAR}: a bar in the experience bar's place (claimed through {@link XpBarSlot}, below every charge bar),
 *   only while it is shown, so the experience bar comes back when it fades;</li>
 *   <li>{@code IRONS}: Iron's own bar.</li>
 * </ul>
 * By default ({@code show = MAGIC}) it shows only while magic is used: a cast or a channelled spell, Iron's spell wheel
 * open, another spell picked on the spell bar or mana spent (a second each), a staff, scroll or other spell item in a hand
 * (not the spell book worn in its slot); two seconds after, it fades, full or not. {@code CONTEXTUAL} also shows it
 * while mana isn't full (Iron's own rule); {@code ALWAYS} always. Never in creative or spectator. Mana that was just
 * spent lingers pale for a moment and then runs down; the part the spell bar's selected spell would take is marked lighter, or the whole
 * fill red when the spell costs more than there is. Iron's own bar ({@code irons_spellbooks:mana_overlay}) is
 * cancelled at its overlay event while another style is chosen; nothing of Iron's is changed.
 *
 * <p>Cost: Iron's is read once per client tick (two static calls, an attribute and a held-item test cached per
 * stack); a frame draws the row of orbs (up to forty 9x9 sprites), the ring (about 300 vertices) or the bar's fills
 * in one draw each, with no allocation; nothing is drawn while it is faded out.
 *
 * @since 0.1.139
 */
public final class ManaHud {
    private static final ResourceLocation IRONS_BAR = ResourceLocation.fromNamespaceAndPath("irons_spellbooks", "mana_overlay");
    private static final ResourceLocation TEXTURE = Camafy.id("textures/gui/mana.png");
    private static final int TEX_W = 64, TEX_H = 32;
    /** The sheet's second row: each sprite in its bright surface colour, for the top line of a filled level. */
    private static final int SURFACE_V = 16;
    private static final int U_EMPTY = 0, U_FULL = 9, U_GHOST = 18, U_COST = 27, U_SHORT = 36;

    /** Mana colours for the ring and the bar (the orbs' sprites carry their own). */
    private static final int FULL = 0x8A63FF, GHOST = 0xCBBCF5, COST = 0xA688FF, SHORT = 0xD0457A, TRACK = 0x000000;

    private static boolean active;

    /** {@code -Dcamafy.manaHudTiming=true}: the draws are timed (for the harness). */
    private static final boolean TIMING = Boolean.getBoolean("camafy.manaHudTiming");
    private static long drawNanos, draws;

    // Per tick (client thread); the frame interpolates between prev and now.
    private static float fraction, shown, prevShown, ghost, prevGhost, alpha, prevAlpha, costFraction;
    private static int ghostHold, linger;
    private static boolean wanted;
    /** Ticks left that count as using magic after mana was spent or another spell picked ({@code show = MAGIC}). */
    private static int useHold;
    private static int lastMana = -1, lastSelection = Integer.MIN_VALUE;
    /** What the last migration did, for the harness: the version the section had, or -1 when it was current. */
    private static int migratedFrom = -1;
    private static boolean migrationRan;

    private ManaHud() {}

    /** Called once from {@code CamafyClient.init}; nothing without the patch or Iron's. */
    public static void init(IEventBus forgeBus, IEventBus modBus) {
        if (!Patches.isOn("irons_mana_hud") || !ModList.get().isLoaded("irons_spellbooks")) return;
        active = true;
        forgeBus.addListener(EventPriority.NORMAL, false, TickEvent.ClientTickEvent.class, ManaHud::tick);
        forgeBus.addListener(EventPriority.HIGH, true, RenderGuiOverlayEvent.Pre.class, ManaHud::hideIrons);
        // A section written with older defaults moves forward as camafy-client.toml loads (show CONTEXTUAL -> MAGIC).
        modBus.addListener((net.minecraftforge.fml.event.config.ModConfigEvent.Loading e) -> {
            if (!net.camacraft.camafy.client.CamafyClientConfig.FILE_NAME.equals(e.getConfig().getFileName())) return;
            migratedFrom = ManaHudConfig.migrate();
            migrationRan = true;
        });
        modBus.addListener((RegisterGuiOverlaysEvent e) -> {
            HudOverlays.below(e, VanillaGuiOverlay.AIR_LEVEL, "mana_orbs", ManaHud::renderOrbs, HudOverlays.Gate.SPECTATOR);
            HudOverlays.above(e, VanillaGuiOverlay.CROSSHAIR, "mana_ring", ManaHud::renderRing, HudOverlays.Gate.SPECTATOR);
        });
        XpBarSlot.claim(Camafy.id("mana_bar"), 10, new XpBarSlot.Claim() {
            @Override
            public boolean active() {
                return ready() && ManaHudConfig.style() == ManaHudConfig.Style.BAR && alpha > 0.5F;
            }

            @Override
            public void render(GuiGraphics graphics, int x, int y, float partialTick) {
                renderBar(graphics, x, y, partialTick);
            }
        });
    }

    /** Whether Iron's could be read (looked up on the first tick, when every registry is filled). */
    private static boolean ready;
    private static boolean lookedUp;

    private static boolean ready() {
        return ready;
    }

    private static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) {
            alpha = prevAlpha = 0F;
            return;
        }
        if (!lookedUp) {
            lookedUp = true;
            ready = IronsManaReader.init();
        }
        if (!ready) return;
        prevShown = shown;
        prevGhost = ghost;
        prevAlpha = alpha;

        ManaHudConfig.Style style = ManaHudConfig.style();
        int max = Math.max(1, IronsManaReader.maxMana(player));
        int mana = Mth.clamp(IronsManaReader.mana(), 0, max);
        float now = mana / (float) max;

        // The shown level eases to the real one; mana just spent stays pale for 12 ticks, then runs down.
        if (now < fraction - 0.0005F) {
            ghost = Math.max(ghost, shown);
            ghostHold = 12;
        }
        fraction = now;
        shown += (now - shown) * 0.35F;
        if (Math.abs(now - shown) < 0.002F) shown = now;
        if (ghost <= shown) {
            ghost = shown;
            ghostHold = 0;
        } else if (ghostHold > 0) {
            ghostHold--;
        } else {
            ghost = Math.max(shown, ghost - Math.max(0.01F, (ghost - shown) * 0.2F));
        }

        // Using magic: mana spent, or another spell picked on the spell bar, counts for a second (then the linger).
        if (lastMana >= 0 && mana < lastMana) useHold = 20;
        lastMana = mana;
        int selection = IronsManaReader.selectionIndex();
        if (lastSelection != Integer.MIN_VALUE && selection != lastSelection) useHold = 20;
        lastSelection = selection;
        if (useHold > 0) useHold--;

        boolean playing = !player.isCreative() && !player.isSpectator();
        boolean usingMagic = IronsManaReader.casting() || IronsManaReader.spellWheelOpen() || useHold > 0
                || IronsManaReader.holdingMagicItem(player);
        wanted = playing && style != ManaHudConfig.Style.IRONS && switch (ManaHudConfig.show()) {
            case ALWAYS -> true;
            case CONTEXTUAL -> mana < max || usingMagic;
            case MAGIC -> usingMagic;
        };
        if (wanted) linger = 40;
        else if (linger > 0) linger--;
        if (!playing || style == ManaHudConfig.Style.IRONS) linger = 0;
        float target = (wanted || linger > 0) ? 1F : 0F;
        alpha = target > alpha ? Math.min(target, alpha + 0.25F) : Math.max(target, alpha - 0.1F);
        if (!playing) alpha = prevAlpha = 0F;

        int cost = alpha > 0F && ManaHudConfig.spellCost() ? IronsManaReader.selectedSpellCost(player) : 0;
        costFraction = cost / (float) max;
    }

    private static void hideIrons(RenderGuiOverlayEvent.Pre event) {
        if (!IRONS_BAR.equals(event.getOverlay().id())) return;
        if (!ready || ManaHudConfig.style() == ManaHudConfig.Style.IRONS) return;
        event.setCanceled(true);
    }

    // ---- drawing ----

    private static float a(float partialTick) {
        return Mth.clamp(Mth.lerp(partialTick, prevAlpha, alpha), 0F, 1F);
    }

    /** The red pulse of a spell that costs more than there is: 0.55 to 1 about once a second. */
    private static float pulse() {
        long t = net.minecraft.Util.getMillis();
        return 0.775F + 0.225F * Mth.sin((t % 1200L) / 1200F * Mth.TWO_PI);
    }

    private static void renderOrbs(ForgeGui gui, GuiGraphics g, float partialTick, int width, int height) {
        if (!ready || ManaHudConfig.style() != ManaHudConfig.Style.ORBS) return;
        long t0 = TIMING ? System.nanoTime() : 0L;
        drawOrbs(gui, g, partialTick, width, height);
        if (TIMING) time(t0);
    }

    private static void time(long t0) {
        drawNanos += System.nanoTime() - t0;
        draws++;
    }

    private static void drawOrbs(ForgeGui gui, GuiGraphics g, float partialTick, int width, int height) {
        float alpha = a(partialTick);
        if (alpha <= 0.01F || !gui.shouldDrawSurvivalElements()) return;
        int y = height - gui.rightHeight;
        gui.rightHeight += 10;
        int right = width / 2 + 91;

        float level = Mth.lerp(partialTick, prevShown, shown);
        float lost = Math.max(level, Mth.lerp(partialTick, prevGhost, ghost));
        boolean short_ = costFraction > 0F && costFraction > level + 0.0005F;
        float costFrom = costFraction > 0F && !short_ ? level - costFraction : level;

        int a = Mth.clamp((int) (alpha * 255F), 0, 255);
        int aShort = Mth.clamp((int) (alpha * pulse() * 255F), 0, 255);
        boolean halves = ManaHudConfig.orbFill() == ManaHudConfig.OrbFill.HALVES;
        // Every sprite of the row in one draw, as GuiGraphics' tinted blit draws one (forty blits were forty draws).
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        RenderSystem.setShaderTexture(0, TEXTURE);
        RenderSystem.setShader(GameRenderer::getPositionColorTexShader);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        Matrix4f m = g.pose().last().pose();
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR_TEX);
        for (int i = 0; i < 10; i++) {
            int x = right - i * 8 - 9;
            float lo = i / 10F;
            orb(bb, m, x, y, U_EMPTY, 1F, a, halves);
            orb(bb, m, x, y, U_GHOST, (lost - lo) * 10F, a, halves);
            if (short_) {
                orb(bb, m, x, y, U_SHORT, (level - lo) * 10F, aShort, halves);
            } else {
                orb(bb, m, x, y, U_COST, (level - lo) * 10F, a, halves);
                orb(bb, m, x, y, U_FULL, (costFrom - lo) * 10F, a, halves);
            }
        }
        BufferUploader.drawWithShader(bb.end());
    }

    /**
     * One orb sprite filled to {@code amount} (0..1, clamped). {@code halves}: a whole orb from three quarters, the
     * right half (towards the full orbs, as the game's half hunger) from a fiftieth, nothing below. Otherwise filled from
     * the bottom inside the round outline to its level (at least two of the seven inner rows), the top row of the fill
     * from the bright surface sprites below the sheet's first row. Vertices as {@code GuiGraphics.innerBlit} writes them.
     */
    private static void orb(BufferBuilder bb, Matrix4f m, int x, int y, int u, float amount, int a, boolean halves) {
        float v = Mth.clamp(amount, 0F, 1F);
        if (v <= 0.02F) return;
        if (v >= 1F || (halves && v >= 0.75F)) {
            quad(bb, m, x, y, 9, 9, u, 0, a);
        } else if (halves) {
            quad(bb, m, x + 4, y, 5, 9, u + 4, 0, a);
        } else {
            int top = 8 - Mth.clamp(Math.round(v * 7F), 2, 7);
            quad(bb, m, x, y + top + 1, 9, 8 - top, u, top + 1, a);
            quad(bb, m, x, y + top, 9, 1, u, SURFACE_V + top, a);
        }
    }

    /** A {@code w} by {@code h} piece of the sheet at ({@code u}, {@code v}) drawn at ({@code x}, {@code y}). */
    private static void quad(BufferBuilder bb, Matrix4f m, int x, int y, int w, int h, int u, int v, int a) {
        float x1 = x, x2 = x + w, y1 = y, y2 = y + h;
        float u0 = u / (float) TEX_W, u1 = (u + w) / (float) TEX_W, v0 = v / (float) TEX_H, v1 = (v + h) / (float) TEX_H;
        bb.vertex(m, x1, y1, 0F).color(255, 255, 255, a).uv(u0, v0).endVertex();
        bb.vertex(m, x1, y2, 0F).color(255, 255, 255, a).uv(u0, v1).endVertex();
        bb.vertex(m, x2, y2, 0F).color(255, 255, 255, a).uv(u1, v1).endVertex();
        bb.vertex(m, x2, y1, 0F).color(255, 255, 255, a).uv(u1, v0).endVertex();
    }

    // The arc: centred on the crosshair, on its left, from 125 to 235 degrees (y down: 180 is straight left), filled upwards.
    private static final int SEGMENTS = 36;
    private static final float RADIUS = 11F, CORE = 0.6F, FEATHER = 0.55F;
    private static final float START = 125F * Mth.DEG_TO_RAD, SPAN = 110F * Mth.DEG_TO_RAD;
    private static final float[] COS = new float[SEGMENTS + 1], SIN = new float[SEGMENTS + 1];

    static {
        for (int i = 0; i <= SEGMENTS; i++) {
            float t = START + SPAN * i / SEGMENTS;
            COS[i] = Mth.cos(t);
            SIN[i] = Mth.sin(t);
        }
    }

    private static void renderRing(ForgeGui gui, GuiGraphics g, float partialTick, int width, int height) {
        if (!ready || ManaHudConfig.style() != ManaHudConfig.Style.RING) return;
        long t0 = TIMING ? System.nanoTime() : 0L;
        drawRing(g, partialTick, width, height);
        if (TIMING) time(t0);
    }

    private static void drawRing(GuiGraphics g, float partialTick, int width, int height) {
        float alpha = a(partialTick);
        if (alpha <= 0.01F) return;
        float level = Mth.lerp(partialTick, prevShown, shown);
        float lost = Math.max(level, Mth.lerp(partialTick, prevGhost, ghost));
        boolean short_ = costFraction > 0F && costFraction > level + 0.0005F;
        float costFrom = costFraction > 0F && !short_ ? level - costFraction : level;
        float cx = width / 2F, cy = height / 2F;

        Matrix4f m = g.pose().last().pose();
        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        arc(vc, m, cx, cy, 0F, 1F, TRACK, 0.45F * alpha);
        arc(vc, m, cx, cy, 0F, lost, GHOST, 0.8F * alpha);
        if (short_) {
            arc(vc, m, cx, cy, 0F, level, SHORT, alpha * pulse());
        } else {
            arc(vc, m, cx, cy, 0F, level, COST, alpha);
            arc(vc, m, cx, cy, 0F, costFrom, FULL, alpha);
        }
        g.flush();
    }

    /** The arc from {@code from} to {@code to} of the span (0..1), with soft edges inside and out. */
    private static void arc(VertexConsumer vc, Matrix4f m, float cx, float cy, float from, float to, int rgb, float alpha) {
        from = Mth.clamp(from, 0F, 1F);
        to = Mth.clamp(to, 0F, 1F);
        if (to <= from || alpha <= 0.004F) return;
        int a = Mth.clamp((int) (alpha * 255F), 0, 255);
        int r = rgb >> 16 & 0xFF, gr = rgb >> 8 & 0xFF, b = rgb & 0xFF;
        float rIn = RADIUS - CORE / 2F, rOut = RADIUS + CORE / 2F;
        float f0 = from * SEGMENTS, f1 = to * SEGMENTS;
        int i0 = (int) Math.floor(f0), i1 = (int) Math.ceil(f1);
        for (int i = i0; i < i1; i++) {
            float s0 = Math.max(f0, i), s1 = Math.min(f1, i + 1);
            float c0, n0, c1, n1;
            if (s0 == i) { c0 = COS[i]; n0 = SIN[i]; } else { float t = START + SPAN * s0 / SEGMENTS; c0 = Mth.cos(t); n0 = Mth.sin(t); }
            if (s1 == i + 1) { c1 = COS[i + 1]; n1 = SIN[i + 1]; } else { float t = START + SPAN * s1 / SEGMENTS; c1 = Mth.cos(t); n1 = Mth.sin(t); }
            band(vc, m, cx, cy, c0, n0, c1, n1, rIn - FEATHER, 0, rIn, a, r, gr, b);
            band(vc, m, cx, cy, c0, n0, c1, n1, rIn, a, rOut, a, r, gr, b);
            band(vc, m, cx, cy, c0, n0, c1, n1, rOut, a, rOut + FEATHER, 0, r, gr, b);
        }
    }

    /** One quad of a ring between two radii, wound as the game's own GUI quads are (it culls the other way). */
    private static void band(VertexConsumer vc, Matrix4f m, float cx, float cy, float c0, float s0, float c1, float s1,
                             float rA, int aA, float rB, int aB, int r, int g, int b) {
        vc.vertex(m, cx + c1 * rA, cy + s1 * rA, 0F).color(r, g, b, aA).endVertex();
        vc.vertex(m, cx + c1 * rB, cy + s1 * rB, 0F).color(r, g, b, aB).endVertex();
        vc.vertex(m, cx + c0 * rB, cy + s0 * rB, 0F).color(r, g, b, aB).endVertex();
        vc.vertex(m, cx + c0 * rA, cy + s0 * rA, 0F).color(r, g, b, aA).endVertex();
    }

    private static void renderBar(GuiGraphics g, int x, int y, float partialTick) {
        long t0 = TIMING ? System.nanoTime() : 0L;
        drawBar(g, x, y, partialTick);
        if (TIMING) time(t0);
    }

    // The bar's fills, handed to GuiGraphics.drawManaged by a runnable that captures nothing (one draw, no allocation).
    private static GuiGraphics barG;
    private static int barX, barY;
    private static float barLevel, barLost, barCostFrom;
    private static boolean barShort;
    private static final Runnable BAR_FILLS = ManaHud::barFills;

    private static void drawBar(GuiGraphics g, int x, int y, float partialTick) {
        barLevel = Mth.lerp(partialTick, prevShown, shown);
        barLost = Math.max(barLevel, Mth.lerp(partialTick, prevGhost, ghost));
        barShort = costFraction > 0F && costFraction > barLevel + 0.0005F;
        barCostFrom = costFraction > 0F && !barShort ? barLevel - costFraction : barLevel;
        barG = g;
        barX = x;
        barY = y;
        HudBar.background(g, x, y, HudBar.Style.XP_BEVEL);
        try {
            g.drawManaged(BAR_FILLS);
        } finally {
            barG = null;
        }
    }

    private static void barFills() {
        GuiGraphics g = barG;
        HudBar.fill(g, barX, barY, barLost, 0xFF000000 | GHOST, HudBar.Style.XP_BEVEL);
        if (barShort) {
            int a = Mth.clamp((int) (pulse() * 255F), 0, 255);
            HudBar.fill(g, barX, barY, barLevel, a << 24 | SHORT, HudBar.Style.XP_BEVEL);
        } else {
            HudBar.fill(g, barX, barY, barLevel, 0xFF000000 | COST, HudBar.Style.XP_BEVEL);
            HudBar.fill(g, barX, barY, barCostFrom, 0xFF000000 | FULL, HudBar.Style.XP_BEVEL);
        }
    }

    /** For the harness: whether it runs, the style, and the shown level, alpha and cost. */
    public static String debug() {
        return "active=" + active + " ready=" + ready + " style=" + ManaHudConfig.style() + " fraction=" + fraction
                + " shown=" + shown + " ghost=" + ghost + " alpha=" + alpha + " cost=" + costFraction + " wanted=" + wanted
                + " show=" + ManaHudConfig.show() + " fill=" + ManaHudConfig.orbFill() + " useHold=" + useHold
                + " wheel=" + (ready && IronsManaReader.spellWheelOpen()) + " migrated=" + (migrationRan ? migratedFrom : -2)
                + (TIMING ? " draws=" + draws + " drawMicros=" + (draws == 0 ? 0 : drawNanos / 1000.0 / draws) : "");
    }

    /** For the harness: starts the draw timing afresh. */
    public static void resetTiming() {
        drawNanos = 0L;
        draws = 0L;
    }
}
