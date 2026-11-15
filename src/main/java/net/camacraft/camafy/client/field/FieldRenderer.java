package net.camacraft.camafy.client.field;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.weather.ShaderPacks;
import net.camacraft.camafy.field.Field;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Draws the fields of the world the client is in, as the energy wall, where and as the game draws its world border:
 * at {@link RenderLevelStageEvent.Stage#AFTER_WEATHER}, which the game fires just before its border. With Fabulous
 * graphics that is inside the weather pass: the weather target is bound, and the game's transparency shader lays that
 * layer over the world by its depth, so the wall writes its depth and its coverage into that target's alpha as the
 * border does (the shader leaves out a layer whose alpha is 0). With Fast and Fancy graphics it is the main target
 * after the world's translucent blocks, depth tested and writing no depth; there the framebuffer's alpha is left alone
 * (alpha factors ZERO, ONE). Under an Oculus shader pack the pack's deferred passes paint over whatever is drawn
 * at that stage (in the harness only stray stripes on glass and water were left), so there the wall is drawn at
 * {@link RenderLevelStageEvent.Stage#AFTER_LEVEL}, after the pack's last pass, into the game's main target, unlit by
 * the pack, as an overlay. Oculus gives a pack the main target's own depth texture to draw the world into, so the
 * world's depth, the held item's included, is still there at that stage and hides the wall as it does without a pack
 * (seen with Complementary Reimagined, BSL, Bliss and Super Duper Vanilla in the harness). A pack that draws the world
 * smaller than the window and enlarges it afterwards (SEUS PTGI HRR) leaves that depth in a corner of the texture,
 * where it would hide the wrong parts of the wall: under the packs named in
 * {@code fields.shaderPacksWithoutWorldDepth} (camafy-client.toml; names holding "HRR" by default) the wall is drawn
 * without the depth test, over terrain and the held item. That stage is handed the projection's pose
 * stack in Forge 1.20.1, so the camera's pose is kept from {@code AFTER_WEATHER} of the same frame.
 *
 * <p>The wall is two layers, both blended over what is behind (never added as light, which washes out to white
 * against a bright sky): a sheet in the field's colour, faint near the camera and stronger with distance, fading
 * upward above eye height so the sky stays readable; and soft diagonal stripes that drift ({@link FieldTexture}), a
 * little lighter than the colour, in a band about eye height, clear near the camera and gone by about 56 blocks (32 at
 * low detail). So a far wall is a soft band of colour and a near one shows its stripes. Seen from outside, the far side
 * of a field is left out (see below), so the two sides' stripes never cross into a lattice; seen from above or below
 * a field of limited height, its far side shows only its fainter sheet.
 * Polygon offset as the border's, no culling (seen from both sides).
 *
 * <p>A circle is cut into pieces on a fixed grid of angles, short near the camera and longer with distance (so the
 * outline holds still as the camera moves), a box's sides likewise on a grid of blocks; only what lies within the
 * render distance and in the view is drawn, in rows that are short at eye height and longer above and below. Pieces
 * are drawn near to far, so with Fabulous graphics a near wall covers a far one. Seen from outside a field and at a
 * height it spans, its far side is left out: it lies wholly behind the near side. No far-plane distance is used
 * anywhere (VS Genesis makes it infinite).
 *
 * <p>Distant Horizons: the wall ends at the game's own render distance (fading over its last fifth), and DH draws its
 * LODs beyond the chunks the game draws, so an LOD is never in front of the wall and the wall is simply drawn over
 * them, as the game's world border is. Writing the LODs' depth first ({@code client.weather.dh.DistantHorizonsDepth},
 * two copies of the depth buffer and a pass over the screen) was tried and cost 2 to 2.6 ms a frame at 3440 by 1441
 * for nothing visible, so it is not done.
 *
 * @since 0.1.100
 */
final class FieldRenderer {
    /** Texture units per block of the stripes; a band every 1.4 blocks or so. */
    private static final double STRIPE_SCALE = 0.35;
    /** Milliseconds for the stripes to drift one tile. */
    private static final long DRIFT_MS = 4000L;
    /** The whole-height wall fades out over this many blocks below the world's top (its bottom is under the ground). */
    private static final double HEIGHT_FADE = 48.0;
    private static final int MAX_COLUMNS = 1024;
    private static final int MAX_ROWS = 40;

    // ------------------------------------------------------------------ one frame's pieces (reused)

    private static double[] x0 = new double[64], z0 = new double[64], x1 = new double[64], z1 = new double[64];
    private static double[] u0 = new double[64], u1 = new double[64], dist = new double[64], yLo = new double[64], yHi = new double[64];
    private static int[] color = new int[64];
    private static float[] strength = new float[64];
    private static boolean[] fades = new boolean[64], back = new boolean[64];
    private static long[] order = new long[64];
    private static int count;
    private static final double[] ROWS = new double[MAX_ROWS];
    /** The stripes' own buffer, filled beside the sheet's (the game's tesselator) in one pass over the pieces. */
    private static BufferBuilder stripeBuffer;

    // ------------------------------------------------------------------ what the last frame did (for the harness)

    private static int lastColumns, lastSheetQuads, lastStripeQuads, frames;
    private static long lastMicros;
    private static String lastTarget = "none";
    private static boolean failed;
    /** Under a shader pack: the camera's pose of this frame, kept at AFTER_WEATHER for the draw at AFTER_LEVEL. */
    private static final Matrix4f PACK_VIEW = new Matrix4f();
    private static boolean packViewKept;
    /** Under a shader pack: whether the pack leaves the world's depth where the wall is drawn, asked once a second. */
    private static boolean packDepth = true;
    private static long packDepthAsked;

    private FieldRenderer() {}

    static void snapshot(Map<String, String> out) {
        out.put("columns", String.valueOf(lastColumns));
        out.put("sheetQuads", String.valueOf(lastSheetQuads));
        out.put("stripeQuads", String.valueOf(lastStripeQuads));
        out.put("drawMicros", String.valueOf(lastMicros));
        out.put("target", lastTarget);
        out.put("frames", String.valueOf(frames));
    }

    private static void nothing() {
        lastColumns = lastSheetQuads = lastStripeQuads = 0;
        lastMicros = 0L;
    }

    static void onRenderStage(RenderLevelStageEvent event) {
        RenderLevelStageEvent.Stage stage = event.getStage();
        if (stage != RenderLevelStageEvent.Stage.AFTER_WEATHER && stage != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        if (FieldsClient.FIELDS.isEmpty()) {
            packViewKept = false;
            nothing();
            return;
        }
        boolean pack = ShaderPacks.inUse();
        Matrix4f view;
        if (stage == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            if (pack) {
                // drawn after the pack's passes, with the camera's pose of this stage
                PACK_VIEW.set(event.getPoseStack().last().pose());
                packViewKept = true;
                return;
            }
            view = event.getPoseStack().last().pose();
        } else {
            if (!pack || !packViewKept) return;
            packViewKept = false;
            view = PACK_VIEW;
        }
        if (failed) {
            nothing();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || !FieldsClient.enabled()) {
            nothing();
            return;
        }
        List<Field> fields = FieldsClient.here(level);
        if (fields.isEmpty()) {
            nothing();
            return;
        }
        long began = System.nanoTime();
        try {
            draw(mc, level, fields, event, view, pack);
        } catch (RuntimeException e) {
            failed = true;
            LogOnce.error(Camafy.LOGGER, "field-render", "[camafy] drawing fields failed; they are off until the game restarts", e);
        }
        lastMicros = (System.nanoTime() - began) / 1000L;
    }

    private static void draw(Minecraft mc, ClientLevel level, List<Field> fields, RenderLevelStageEvent event, Matrix4f view, boolean pack) {
        Vec3 cam = event.getCamera().getPosition();
        double time = level.getGameTime() + event.getPartialTick();
        double range = Math.max(32.0, mc.options.getEffectiveRenderDistance() * 16.0);
        boolean low = FieldClientConfig.detail() == FieldClientConfig.Detail.LOW;
        float opacity = FieldClientConfig.opacity();
        Frustum frustum = event.getFrustum();

        count = 0;
        for (Field f : fields) {
            double lo = Math.max(f.minY(), level.getMinBuildHeight());
            double hi = Math.min(f.maxY(), level.getMaxBuildHeight());
            if (hi - lo < 0.01) continue;
            Field.Shape shape = f.shapeAt(time);
            if (shape.edgeDistance(cam.x, cam.z) > range) continue;
            float a = ((f.color() >>> 24) & 0xFF) / 255.0F * opacity;
            if (a <= 0.002F) continue;
            boolean outside = !shape.contains(cam.x, cam.z);
            if (shape.kind() == Field.Kind.CIRCLE) circle(shape, outside, cam, range, low, frustum, lo, hi, f.color(), a, f.wholeHeight());
            else box(shape, outside, cam, range, low, frustum, lo, hi, f.color(), a, f.wholeHeight());
        }
        lastColumns = count;
        if (count == 0) {
            lastSheetQuads = lastStripeQuads = 0;
            return;
        }
        // near to far: the distance in 1/1024 blocks above the piece's index
        for (int i = 0; i < count; i++) order[i] = ((long) Math.min(1.0E9, dist[i] * 1024.0) << 20) | i;
        Arrays.sort(order, 0, count);

        // both layers in one pass over the pieces
        BufferBuilder sheets = Tesselator.getInstance().getBuilder();
        if (stripeBuffer == null) stripeBuffer = new BufferBuilder(1 << 15);
        BufferBuilder stripes = stripeBuffer;
        sheets.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        stripes.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        double drift = (Util.getMillis() % DRIFT_MS) / (double) DRIFT_MS;
        double vBase = Math.floor(cam.y * STRIPE_SCALE);
        int[] made = new int[2];
        try {
            for (int n = 0; n < count; n++) piece(sheets, stripes, (int) (order[n] & 0xFFFFF), cam, range, low, drift, vBase, made);
        } catch (RuntimeException e) {
            // never leave the game's tesselator half built
            sheets.discard();
            stripes.discard();
            throw e;
        }
        lastSheetQuads = made[0];
        lastStripeQuads = made[1];

        RenderTarget weather = mc.levelRenderer.getWeatherTarget();
        boolean fabulous = !pack && Minecraft.useShaderTransparency() && weather != null;
        // where the game draws its border now (another listener may have left something else bound); under a shader
        // pack the main target, which holds the pack's finished picture
        if (fabulous) weather.bindWrite(false);
        else mc.getMainRenderTarget().bindWrite(false);
        boolean depthTest = true;
        if (pack) {
            long now = Util.getMillis();
            if (now - packDepthAsked > 1000L || now < packDepthAsked) {
                packDepthAsked = now;
                packDepth = FieldClientConfig.packHasWorldDepth(ShaderPacks.name());
            }
            depthTest = packDepth;
        }
        lastTarget = pack ? (depthTest ? "shader-pack" : "shader-pack-no-depth") : fabulous ? "weather" : "main";

        PoseStack modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        modelView.setIdentity();
        modelView.mulPoseMatrix(view);
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        if (depthTest) RenderSystem.enableDepthTest();
        else RenderSystem.disableDepthTest();
        RenderSystem.depthFunc(org.lwjgl.opengl.GL11.GL_LEQUAL);
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        RenderSystem.polygonOffset(-3.0F, -3.0F);
        RenderSystem.enablePolygonOffset();
        // an ordinary blend over what is behind; with Fabulous the layer's alpha takes the coverage (the transparency
        // shader reads it), without it the framebuffer's alpha is left alone
        if (fabulous) {
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        } else {
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
        }
        try {
            RenderSystem.depthMask(fabulous);
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            BufferUploader.drawWithShader(sheets.end());
            // the stripes lie on the sheet: tested against its depth, writing none of their own
            RenderSystem.depthMask(false);
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, FieldTexture.get());
            BufferUploader.drawWithShader(stripes.end());   // an empty buffer draws nothing
        } finally {
            RenderSystem.polygonOffset(0.0F, 0.0F);
            RenderSystem.disablePolygonOffset();
            RenderSystem.enableDepthTest();
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            RenderSystem.defaultBlendFunc();
            // as the game left it at this stage: writing depth with Fabulous (the weather pass), not without; after the
            // level (under a shader pack) writing, or the hand's depth clear that follows would do nothing
            RenderSystem.depthMask(fabulous || pack);
            modelView.popPose();
            RenderSystem.applyModelViewMatrix();
            if (fabulous) weather.bindWrite(false);
        }
        frames++;
    }

    // ------------------------------------------------------------------ cutting the outline

    /** Piece length wanted at a distance: short near the camera, longer far off. */
    private static double pieceLength(double d, boolean low) {
        return low ? Math.max(3.0, Math.min(96.0, d * 0.4)) : Math.max(1.0, Math.min(64.0, d * 0.2));
    }

    private static double flat(double dx, double dz) {
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static void circle(Field.Shape s, boolean outside, Vec3 cam, double range, boolean low, Frustum frustum,
                               double lo, double hi, int argb, float a, boolean whole) {
        double r = s.radius();
        if (r < 0.25) return;
        double dx = cam.x - s.x(), dz = cam.z - s.z(), d = flat(dx, dz);
        double from, to;
        if (d < 1.0E-6) {
            if (r > range) return;
            from = 0.0;
            to = Math.PI * 2.0;
        } else {
            double c = (d * d + r * r - range * range) / (2.0 * d * r);
            if (c >= 1.0) return;
            double toward = Math.atan2(dz, dx);
            double half = c <= -1.0 ? Math.PI : Math.acos(c);
            from = toward - half;
            to = toward + half;
        }
        // a grid of 2^m angles round the circle, its finest step about half a block at this radius
        int m = (int) Math.max(6, Math.min(30, Math.ceil(Math.log(Math.PI * 2.0 * r / 0.5) / Math.log(2.0))));
        long cells = 1L << m;
        double step = Math.PI * 2.0 / cells;
        // never a piece wider than a 32nd of the circle, so a small circle stays round
        int widest = (int) Math.max(0, Math.floor(Math.log((Math.PI / 16.0) / step) / Math.log(2.0)));
        long i = (long) Math.floor(from / step), end = (long) Math.ceil(to / step);
        // a whole number of stripe tiles round the circle, so the stripes meet where the circle closes
        double around = Math.max(1.0, Math.round(Math.PI * 2.0 * r * STRIPE_SCALE));
        double perRadian = around / (Math.PI * 2.0);
        double uBase = Math.floor(i * step * perRadian);
        double cosA = Math.cos(i * step), sinA = Math.sin(i * step);
        while (i < end && count < MAX_COLUMNS) {
            double angle = i * step;
            double px = s.x() + r * cosA, pz = s.z() + r * sinA;
            double want = pieceLength(flat(px - cam.x, pz - cam.z), low) / r;
            int k = (int) Math.max(0, Math.min(widest, Math.floor(Math.log(Math.max(want, step) / step) / Math.log(2.0))));
            while (k > 0 && (i & ((1L << k) - 1)) != 0) k--;
            long j = Math.min(end, i + (1L << k));
            double angle2 = j * step;
            double cosB = Math.cos(angle2), sinB = Math.sin(angle2);
            double qx = s.x() + r * cosB, qz = s.z() + r * sinB;
            // seen from outside, a piece whose outer face is turned from the camera is the far side
            boolean far = false;
            if (outside) {
                double mid = (angle + angle2) * 0.5;
                double nx = Math.cos(mid), nz = Math.sin(mid);
                far = (cam.x - (px + qx) * 0.5) * nx + (cam.z - (pz + qz) * 0.5) * nz < 0.0;
            }
            add(px, pz, qx, qz, angle * perRadian - uBase, angle2 * perRadian - uBase, far, cam, range, frustum, lo, hi, argb, a, whole);
            i = j;
            cosA = cosB;
            sinA = sinB;
        }
    }

    private static void box(Field.Shape s, boolean outside, Vec3 cam, double range, boolean low, Frustum frustum,
                            double lo, double hi, int argb, float a, boolean whole) {
        if (s.halfX() < 0.05 && s.halfZ() < 0.05) return;
        side(true, s.minZ(), s.minX(), s.maxX(), outside && cam.z > s.minZ(), cam, range, low, frustum, lo, hi, argb, a, whole);
        side(true, s.maxZ(), s.minX(), s.maxX(), outside && cam.z < s.maxZ(), cam, range, low, frustum, lo, hi, argb, a, whole);
        side(false, s.minX(), s.minZ(), s.maxZ(), outside && cam.x > s.minX(), cam, range, low, frustum, lo, hi, argb, a, whole);
        side(false, s.maxX(), s.minZ(), s.maxZ(), outside && cam.x < s.maxX(), cam, range, low, frustum, lo, hi, argb, a, whole);
    }

    /** One side of a box: along x at z = {@code at} when {@code alongX}, else along z at x = {@code at}. */
    private static void side(boolean alongX, double at, double from, double to, boolean far, Vec3 cam, double range, boolean low,
                             Frustum frustum, double lo, double hi, int argb, float a, boolean whole) {
        double across = alongX ? at - cam.z : at - cam.x;
        if (Math.abs(across) >= range || to - from < 0.01) return;
        double reach = Math.sqrt(range * range - across * across);
        double mid = alongX ? cam.x : cam.z;
        double p = Math.max(from, mid - reach), end = Math.min(to, mid + reach);
        double uBase = Math.floor(p * STRIPE_SCALE);
        while (p < end - 1.0E-6 && count < MAX_COLUMNS) {
            double near = flat(p - mid, across);
            double piece = 0.5;
            double want = pieceLength(near, low);
            while (piece * 2.0 <= want && piece < 256.0) piece *= 2.0;
            // the next line of that grid past p: pieces stay put as the camera moves
            double next = Math.min(end, (Math.floor(p / piece + 1.0E-9) + 1.0) * piece);
            if (alongX) add(p, at, next, at, p * STRIPE_SCALE - uBase, next * STRIPE_SCALE - uBase, far, cam, range, frustum, lo, hi, argb, a, whole);
            else add(at, p, at, next, p * STRIPE_SCALE - uBase, next * STRIPE_SCALE - uBase, far, cam, range, frustum, lo, hi, argb, a, whole);
            p = next;
        }
    }

    private static void add(double ax, double az, double bx, double bz, double ua, double ub, boolean far, Vec3 cam, double range,
                            Frustum frustum, double lo, double hi, int argb, float a, boolean whole) {
        // the far side seen from outside at a height the field spans lies wholly behind its near side: left out (as
        // Fabulous graphics' depth would hide it), so the look is the same with every graphics setting
        if (far && cam.y >= lo && cam.y <= hi) return;
        double d = flat((ax + bx) * 0.5 - cam.x, (az + bz) * 0.5 - cam.z);
        if (d > range + 8.0) return;
        if (frustum != null && !frustum.isVisible(new AABB(Math.min(ax, bx) - 0.1, lo, Math.min(az, bz) - 0.1, Math.max(ax, bx) + 0.1, hi, Math.max(az, bz) + 0.1))) return;
        if (count == x0.length) grow();
        x0[count] = ax;
        z0[count] = az;
        x1[count] = bx;
        z1[count] = bz;
        u0[count] = ua;
        u1[count] = ub;
        dist[count] = d;
        yLo[count] = lo;
        yHi[count] = hi;
        color[count] = argb;
        strength[count] = a;
        fades[count] = whole;
        back[count] = far;
        count++;
    }

    private static void grow() {
        int n = x0.length * 2;
        x0 = Arrays.copyOf(x0, n);
        z0 = Arrays.copyOf(z0, n);
        x1 = Arrays.copyOf(x1, n);
        z1 = Arrays.copyOf(z1, n);
        u0 = Arrays.copyOf(u0, n);
        u1 = Arrays.copyOf(u1, n);
        dist = Arrays.copyOf(dist, n);
        yLo = Arrays.copyOf(yLo, n);
        yHi = Arrays.copyOf(yHi, n);
        color = Arrays.copyOf(color, n);
        strength = Arrays.copyOf(strength, n);
        fades = Arrays.copyOf(fades, n);
        back = Arrays.copyOf(back, n);
        order = Arrays.copyOf(order, n);
    }

    // ------------------------------------------------------------------ one piece's rows

    /** The heights a piece is cut at: fine near eye height, coarser away from it and with distance. Sorted. */
    private static int rows(double lo, double hi, double eye, double d, boolean low, boolean whole) {
        int n = 0;
        double y0 = Math.max(lo, Math.min(hi, eye));
        ROWS[n++] = lo;
        ROWS[n++] = hi;
        if (y0 > lo && y0 < hi) ROWS[n++] = y0;
        double first = low ? Math.max(4.0, d) : Math.max(1.5, d * 0.5);
        double grow = low ? 3.0 : 2.5;
        for (double y = y0, step = first; y < hi && n < MAX_ROWS - 4; step *= grow) {
            y += step;
            if (y < hi) ROWS[n++] = y;
        }
        for (double y = y0, step = first; y > lo && n < MAX_ROWS - 4; step *= grow) {
            y -= step;
            if (y > lo) ROWS[n++] = y;
        }
        if (whole && hi - HEIGHT_FADE > lo) ROWS[n++] = hi - HEIGHT_FADE;
        Arrays.sort(ROWS, 0, n);
        int kept = 1;
        for (int i = 1; i < n; i++) if (ROWS[i] - ROWS[kept - 1] > 0.05) ROWS[kept++] = ROWS[i];
        return kept;
    }

    private static double smooth(double edge0, double edge1, double x) {
        double t = Math.max(0.0, Math.min(1.0, (x - edge0) / (edge1 - edge0)));
        return t * t * (3.0 - 2.0 * t);
    }

    private static final int[] SHEET_A = new int[MAX_ROWS], SHEET_B = new int[MAX_ROWS], STRIPE_A = new int[MAX_ROWS], STRIPE_B = new int[MAX_ROWS];

    /** Emits one piece's quads of both layers. */
    private static void piece(BufferBuilder sheets, BufferBuilder stripes, int c, Vec3 cam, double range, boolean low,
                              double drift, double vBase, int[] made) {
        double reach = low ? 32.0 : 56.0;
        boolean striped = !back[c] && dist[c] < reach + 4.0;
        int n = rows(yLo[c], yHi[c], cam.y, dist[c], low, fades[c]);
        double dhA = flat(x0[c] - cam.x, z0[c] - cam.z), dhB = flat(x1[c] - cam.x, z1[c] - cam.z);
        double edgeA = 1.0 - smooth(range * 0.8, range, dhA), edgeB = 1.0 - smooth(range * 0.8, range, dhB);
        double s = strength[c] * (back[c] ? 0.55 : 1.0);
        for (int r = 0; r < n; r++) {
            double y = ROWS[r], dy = y - cam.y;
            double heights = fades[c] ? 1.0 - smooth(yHi[c] - HEIGHT_FADE, yHi[c], y) : 1.0;
            // the sheet thins above eye height, so a tall wall leaves the sky readable
            double up = dy > 0.0 ? 1.0 - 0.7 * smooth(12.0, 120.0, dy) : 1.0;
            double dA = Math.sqrt(dhA * dhA + dy * dy), dB = Math.sqrt(dhB * dhB + dy * dy);
            SHEET_A[r] = alpha(s * heights * up * edgeA * (0.12 + 0.18 * smooth(8.0, 64.0, dA)));
            SHEET_B[r] = alpha(s * heights * up * edgeB * (0.12 + 0.18 * smooth(8.0, 64.0, dB)));
            if (striped) {
                // a band about eye height, clear near the camera
                double band = (1.0 - smooth(4.0, 22.0, Math.abs(dy))) * heights * 0.5 * strength[c];
                STRIPE_A[r] = alpha(band * edgeA * (1.0 - smooth(reach * 0.35, reach, dA)));
                STRIPE_B[r] = alpha(band * edgeB * (1.0 - smooth(reach * 0.35, reach, dB)));
            }
        }
        int rgb = color[c];
        int red = (rgb >> 16) & 0xFF, green = (rgb >> 8) & 0xFF, blue = rgb & 0xFF;
        // the stripes a little lighter than the colour: lit, not just coloured
        int sr = red + (255 - red) * 7 / 20, sg = green + (255 - green) * 7 / 20, sb = blue + (255 - blue) * 7 / 20;
        float ax = (float) (x0[c] - cam.x), az = (float) (z0[c] - cam.z), bx = (float) (x1[c] - cam.x), bz = (float) (z1[c] - cam.z);
        float ua = (float) (u0[c] + drift), ub = (float) (u1[c] + drift);
        for (int r = 0; r + 1 < n; r++) {
            float fy0 = (float) (ROWS[r] - cam.y), fy1 = (float) (ROWS[r + 1] - cam.y);
            if ((SHEET_A[r] | SHEET_A[r + 1] | SHEET_B[r] | SHEET_B[r + 1]) != 0) {
                sheets.vertex(ax, fy0, az).color(red, green, blue, SHEET_A[r]).endVertex();
                sheets.vertex(ax, fy1, az).color(red, green, blue, SHEET_A[r + 1]).endVertex();
                sheets.vertex(bx, fy1, bz).color(red, green, blue, SHEET_B[r + 1]).endVertex();
                sheets.vertex(bx, fy0, bz).color(red, green, blue, SHEET_B[r]).endVertex();
                made[0]++;
            }
            if (striped && (STRIPE_A[r] | STRIPE_A[r + 1] | STRIPE_B[r] | STRIPE_B[r + 1]) != 0) {
                float v0 = (float) (ROWS[r] * STRIPE_SCALE - vBase + drift), v1 = (float) (ROWS[r + 1] * STRIPE_SCALE - vBase + drift);
                stripes.vertex(ax, fy0, az).uv(ua, v0).color(sr, sg, sb, STRIPE_A[r]).endVertex();
                stripes.vertex(ax, fy1, az).uv(ua, v1).color(sr, sg, sb, STRIPE_A[r + 1]).endVertex();
                stripes.vertex(bx, fy1, bz).uv(ub, v1).color(sr, sg, sb, STRIPE_B[r + 1]).endVertex();
                stripes.vertex(bx, fy0, bz).uv(ub, v0).color(sr, sg, sb, STRIPE_B[r]).endVertex();
                made[1]++;
            }
        }
    }

    private static int alpha(double a) {
        return (int) Math.max(0, Math.min(255, Math.round(a * 255.0)));
    }
}
