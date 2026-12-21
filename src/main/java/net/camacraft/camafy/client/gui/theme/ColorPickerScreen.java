package net.camacraft.camafy.client.gui.theme;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * A colour picker in the {@link DashboardTheme} look (0.1.161): a wheel for hue and saturation, a slider for
 * brightness, a hex field, a row of presets, and a preview of the colour where it will be used. Any menu of the pack
 * opens it over itself with {@link #open}:
 *
 * <pre>{@code
 * ColorPickerScreen.builder(Component.literal("Claim colour"), 0x3FA7FF)
 *         .presets(0xE0473C, 0xF2B233, 0x55D46A, 0x7FA2FF)
 *         .sample((g, x, y, w, h, rgb) -> g.fill(x, y, x + w, y + h, 0xFF000000 | rgb))
 *         .extra(Component.literal("Automatic"), () -> setColour(0))
 *         .onPick(rgb -> setColour(rgb))
 *         .open(this);
 * }</pre>
 *
 * Done hands the colour (0xRRGGBB) to {@code onPick} and goes back to the screen it was opened from; Cancel and Escape
 * go back and change nothing. The wheel is one small texture made the first time a picker opens; nothing runs while
 * no picker is open.
 */
public final class ColorPickerScreen extends Screen {
    /** Draws the colour where it will be used (a claim on a map, a name, a banner) in the box given. */
    @FunctionalInterface
    public interface Sample {
        void draw(GuiGraphics g, int x, int y, int w, int h, int rgb);
    }

    /** The presets every picker offers unless it names its own: the sixteen chat colours' brighter half and a few between. */
    public static final int[] DEFAULT_PRESETS = {
            0xE0473C, 0xF2793A, 0xF2B233, 0xF5E663, 0x9BDB4D, 0x55D46A, 0x3CC9A7, 0x4FC3F7,
            0x7FA2FF, 0x5B6CFF, 0x9B6BFF, 0xD86BFF, 0xFF6BB5, 0xFFFFFF, 0xA0A4B0, 0x3A3D48
    };

    private static final ResourceLocation WHEEL = new ResourceLocation("camafy", "dynamic/color_wheel");
    private static final int WHEEL_PIXELS = 256;
    private static boolean wheelMade;

    private static final int PANEL_W = 268, PANEL_H = 178;
    private static final int WHEEL_SIZE = 112, SLIDER_W = 12;

    /** Builds a picker; see the class comment. */
    public static final class Builder {
        private final Component title;
        private final int initial;
        private int[] presets = DEFAULT_PRESETS;
        @Nullable
        private Sample sample;
        @Nullable
        private Component extraLabel;
        @Nullable
        private Runnable extraAction;
        private IntConsumer onPick = rgb -> {};

        private Builder(Component title, int initial) {
            this.title = title;
            this.initial = initial & 0xFFFFFF;
        }

        /** The colours offered as one click each (at most sixteen are shown). */
        public Builder presets(int... colours) {
            this.presets = colours.clone();
            return this;
        }

        /** How the colour looks where it will be used; without one the picker shows the colour before and now. */
        public Builder sample(Sample sample) {
            this.sample = sample;
            return this;
        }

        /** One more button beside Done and Cancel (a "no colour" or "automatic" choice): it runs the action and goes back. */
        public Builder extra(Component label, Runnable action) {
            this.extraLabel = label;
            this.extraAction = action;
            return this;
        }

        /** Called with 0xRRGGBB when the player presses Done. */
        public Builder onPick(IntConsumer onPick) {
            this.onPick = onPick;
            return this;
        }

        public ColorPickerScreen build(@Nullable Screen parent) {
            return new ColorPickerScreen(this, parent);
        }

        /** Opens the picker over {@code parent} (the screen shown again when it closes). */
        public ColorPickerScreen open(@Nullable Screen parent) {
            ColorPickerScreen screen = build(parent);
            Minecraft.getInstance().setScreen(screen);
            return screen;
        }
    }

    public static Builder builder(Component title, int initialRgb) {
        return new Builder(title, initialRgb);
    }

    private final Builder spec;
    @Nullable
    private final Screen parent;
    private final int before;
    /** Hue 0..1, saturation 0..1, brightness 0..1. */
    private float hue, saturation, brightness;
    private int left, top;
    private int wheelX, wheelY, sliderX;
    @Nullable
    private EditBox hexBox;
    /** While set, the hex field is being filled by the picker itself: its responder leaves the colour alone. */
    private boolean settingHex;
    /** What a drag that began on the wheel (1) or the slider (2) moves. */
    private int dragging;
    private final List<int[]> presetHits = new ArrayList<>();

    private ColorPickerScreen(Builder spec, @Nullable Screen parent) {
        super(spec.title);
        this.spec = spec;
        this.parent = parent;
        this.before = spec.initial;
        setRgb(spec.initial == 0 ? 0x7FA2FF : spec.initial);
    }

    // ---- the colour ----

    /** The colour picked so far, 0xRRGGBB. */
    public int rgb() {
        return Mth.hsvToRgb(Mth.clamp(hue, 0f, 0.9999f), saturation, brightness) & 0xFFFFFF;
    }

    /** Sets the picker to a colour (the wheel, the slider and the hex field follow). */
    public void setRgb(int rgb) {
        float[] hsv = rgbToHsv(rgb & 0xFFFFFF);
        // a grey has no hue of its own: the wheel's marker keeps the hue it had
        if (hsv[1] > 0f) hue = hsv[0];
        saturation = hsv[1];
        brightness = hsv[2];
        syncHex();
    }

    /** {hue, saturation, brightness}, each 0..1, of 0xRRGGBB. */
    public static float[] rgbToHsv(int rgb) {
        float r = (rgb >> 16 & 0xFF) / 255f, g = (rgb >> 8 & 0xFF) / 255f, b = (rgb & 0xFF) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        float delta = max - min;
        float h;
        if (delta <= 0f) h = 0f;
        else if (max == r) h = ((g - b) / delta) % 6f;
        else if (max == g) h = (b - r) / delta + 2f;
        else h = (r - g) / delta + 4f;
        h /= 6f;
        if (h < 0f) h += 1f;
        return new float[]{h, max <= 0f ? 0f : delta / max, max};
    }

    /** "#RRGGBB" or "RRGGBB" (also the three-digit short form) as 0xRRGGBB, or -1. */
    public static int parseHex(String text) {
        String s = text.trim();
        if (s.startsWith("#")) s = s.substring(1);
        if (s.length() == 3) s = "" + s.charAt(0) + s.charAt(0) + s.charAt(1) + s.charAt(1) + s.charAt(2) + s.charAt(2);
        if (s.length() != 6) return -1;
        try {
            return Integer.parseInt(s, 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void syncHex() {
        if (hexBox == null) return;
        settingHex = true;
        hexBox.setValue(String.format(Locale.ROOT, "%06X", rgb()));
        settingHex = false;
    }

    // ---- layout ----

    @Override
    protected void init() {
        left = (width - PANEL_W) / 2;
        top = Math.max(4, (height - PANEL_H) / 2);
        wheelX = left + 10;
        wheelY = top + 28;
        sliderX = wheelX + WHEEL_SIZE + 8;
        int rightX = sliderX + SLIDER_W + 12;
        int rightW = left + PANEL_W - 10 - rightX;

        hexBox = new EditBox(font, rightX + 14, top + 28 + 60 + 10, 52, 12, Component.translatableWithFallback("camafy.colorpicker.hex", "Hex"));
        hexBox.setBordered(false);
        hexBox.setMaxLength(7);
        hexBox.setFilter(s -> s.matches("#?[0-9a-fA-F]{0,6}"));
        hexBox.setResponder(s -> {
            if (settingHex) return;
            int parsed = parseHex(s);
            if (parsed < 0) return;
            float[] hsv = rgbToHsv(parsed);
            if (hsv[1] > 0f) hue = hsv[0];
            saturation = hsv[1];
            brightness = hsv[2];
        });
        addRenderableWidget(hexBox);
        syncHex();

        int by = top + PANEL_H - 26;
        int bw = spec.extraLabel == null ? 80 : 76;
        int x = left + PANEL_W - 10 - bw;
        addRenderableWidget(ThemedButton.of(Component.translatable("gui.done"), x, by, bw, 18, b -> done()));
        x -= bw + 4;
        addRenderableWidget(ThemedButton.of(Component.translatable("gui.cancel"), x, by, bw, 18, b -> onClose()));
        if (spec.extraLabel != null) {
            x -= bw + 4;
            addRenderableWidget(ThemedButton.of(spec.extraLabel, Math.max(left + 10, x), by, bw, 18, b -> {
                onClose();
                if (spec.extraAction != null) spec.extraAction.run();
            }));
        }
        // presets: two rows of eight, right of the slider, under the hex field
        presetHits.clear();
        int cell = Math.max(10, Math.min(14, (rightW + 2) / 8));
        int py = top + 28 + 60 + 30;
        for (int i = 0; i < Math.min(16, spec.presets.length); i++) {
            int px = rightX + (i % 8) * cell, pyy = py + (i / 8) * cell;
            presetHits.add(new int[]{px, pyy, cell - 2, spec.presets[i] & 0xFFFFFF});
        }
    }

    private void done() {
        int picked = rgb();
        onClose();
        spec.onPick.accept(picked);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        DashboardTheme.panel(g, left, top, PANEL_W, PANEL_H);
        DashboardTheme.header(g, left, top, PANEL_W, 20, 0xFF000000 | rgb());
        g.drawString(font, title, left + 10, top + 6, DashboardTheme.TEXT, false);

        drawWheel(g);
        drawSlider(g);

        int rightX = sliderX + SLIDER_W + 12;
        int rightW = left + PANEL_W - 10 - rightX;
        int sampleY = top + 28, sampleH = 60;
        g.fill(rightX - 1, sampleY - 1, rightX + rightW + 1, sampleY + sampleH + 1, DashboardTheme.LINE);
        if (spec.sample != null) {
            g.enableScissor(rightX, sampleY, rightX + rightW, sampleY + sampleH);
            spec.sample.draw(g, rightX, sampleY, rightW, sampleH, rgb());
            g.disableScissor();
        } else {
            g.fill(rightX, sampleY, rightX + rightW / 2, sampleY + sampleH, 0xFF000000 | before);
            g.fill(rightX + rightW / 2, sampleY, rightX + rightW, sampleY + sampleH, 0xFF000000 | rgb());
        }
        if (hexBox != null) {
            DashboardTheme.field(g, hexBox);
            g.drawString(font, "#", hexBox.getX() - 12, hexBox.getY(), DashboardTheme.MUTED, false);
            // the colour before, beside the field: a click puts it back
            int bx = hexBox.getX() + hexBox.getWidth() + 10;
            g.fill(bx - 1, hexBox.getY() - 3, bx + 21, hexBox.getY() + 11, DashboardTheme.LINE);
            g.fill(bx, hexBox.getY() - 2, bx + 10, hexBox.getY() + 10, 0xFF000000 | before);
            g.fill(bx + 10, hexBox.getY() - 2, bx + 20, hexBox.getY() + 10, 0xFF000000 | rgb());
        }
        for (int[] p : presetHits) {
            boolean hover = mouseX >= p[0] && mouseX < p[0] + p[2] && mouseY >= p[1] && mouseY < p[1] + p[2];
            g.fill(p[0] - 1, p[1] - 1, p[0] + p[2] + 1, p[1] + p[2] + 1, hover ? DashboardTheme.FIELD_EDGE_FOCUSED : DashboardTheme.LINE);
            g.fill(p[0], p[1], p[0] + p[2], p[1] + p[2], 0xFF000000 | p[3]);
        }
        super.render(g, mouseX, mouseY, partialTick);
    }

    private void drawWheel(GuiGraphics g) {
        ensureWheel();
        RenderSystem.enableBlend();
        g.setColor(brightness, brightness, brightness, 1f);
        g.blit(WHEEL, wheelX, wheelY, WHEEL_SIZE, WHEEL_SIZE, 0f, 0f, WHEEL_PIXELS, WHEEL_PIXELS, WHEEL_PIXELS, WHEEL_PIXELS);
        g.setColor(1f, 1f, 1f, 1f);
        // the marker: where the hue and the saturation are
        double angle = hue * Math.PI * 2;
        double radius = saturation * (WHEEL_SIZE / 2.0 - 1);
        int mx = wheelX + WHEEL_SIZE / 2 + (int) Math.round(Math.cos(angle) * radius);
        int my = wheelY + WHEEL_SIZE / 2 - (int) Math.round(Math.sin(angle) * radius);
        ring(g, mx, my);
    }

    private void drawSlider(GuiGraphics g) {
        int full = Mth.hsvToRgb(Mth.clamp(hue, 0f, 0.9999f), saturation, 1f) & 0xFFFFFF;
        g.fill(sliderX - 1, wheelY - 1, sliderX + SLIDER_W + 1, wheelY + WHEEL_SIZE + 1, DashboardTheme.LINE);
        g.fillGradient(sliderX, wheelY, sliderX + SLIDER_W, wheelY + WHEEL_SIZE, 0xFF000000 | full, 0xFF000000);
        int y = wheelY + Math.round((1f - brightness) * (WHEEL_SIZE - 1));
        g.fill(sliderX - 2, y - 1, sliderX + SLIDER_W + 2, y + 2, 0xFF000000);
        g.fill(sliderX - 2, y, sliderX + SLIDER_W + 2, y + 1, 0xFFFFFFFF);
    }

    /** A 5 by 5 ring, white inside black, readable on any colour. */
    private static void ring(GuiGraphics g, int x, int y) {
        g.fill(x - 3, y - 3, x + 4, y - 2, 0xFF000000);
        g.fill(x - 3, y + 3, x + 4, y + 4, 0xFF000000);
        g.fill(x - 3, y - 2, x - 2, y + 3, 0xFF000000);
        g.fill(x + 3, y - 2, x + 4, y + 3, 0xFF000000);
        g.fill(x - 2, y - 2, x + 3, y - 1, 0xFFFFFFFF);
        g.fill(x - 2, y + 2, x + 3, y + 3, 0xFFFFFFFF);
        g.fill(x - 2, y - 1, x - 1, y + 2, 0xFFFFFFFF);
        g.fill(x + 2, y - 1, x + 3, y + 2, 0xFFFFFFFF);
    }

    /** The wheel at full brightness: hue by angle, saturation by distance from the centre, a soft edge. Made once. */
    private static void ensureWheel() {
        if (wheelMade) return;
        NativeImage image = new NativeImage(WHEEL_PIXELS, WHEEL_PIXELS, true);
        double c = (WHEEL_PIXELS - 1) / 2.0, r = WHEEL_PIXELS / 2.0 - 1;
        for (int y = 0; y < WHEEL_PIXELS; y++) {
            for (int x = 0; x < WHEEL_PIXELS; x++) {
                double dx = x - c, dy = c - y;
                double d = Math.sqrt(dx * dx + dy * dy);
                double alpha = Mth.clamp(r - d + 0.5, 0, 1);
                if (alpha <= 0) {
                    image.setPixelRGBA(x, y, 0);
                    continue;
                }
                double h = Math.atan2(dy, dx) / (Math.PI * 2);
                if (h < 0) h += 1;
                int rgb = Mth.hsvToRgb((float) Math.min(h, 0.9999), (float) Math.min(1, d / r), 1f);
                // NativeImage holds ABGR
                int abgr = (int) Math.round(alpha * 255) << 24 | (rgb & 0xFF) << 16 | (rgb & 0xFF00) | (rgb >> 16 & 0xFF);
                image.setPixelRGBA(x, y, abgr);
            }
        }
        DynamicTexture texture = new DynamicTexture(image);
        texture.setFilter(true, false);
        Minecraft.getInstance().getTextureManager().register(WHEEL, texture);
        wheelMade = true;
    }

    // ---- input ----

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            double dx = mouseX - (wheelX + WHEEL_SIZE / 2.0), dy = mouseY - (wheelY + WHEEL_SIZE / 2.0);
            if (dx * dx + dy * dy <= (WHEEL_SIZE / 2.0 + 2) * (WHEEL_SIZE / 2.0 + 2)) {
                dragging = 1;
                pickWheel(mouseX, mouseY);
                return true;
            }
            if (mouseX >= sliderX - 2 && mouseX < sliderX + SLIDER_W + 2 && mouseY >= wheelY - 2 && mouseY < wheelY + WHEEL_SIZE + 2) {
                dragging = 2;
                pickSlider(mouseY);
                return true;
            }
            for (int[] p : presetHits) {
                if (mouseX >= p[0] && mouseX < p[0] + p[2] && mouseY >= p[1] && mouseY < p[1] + p[2]) {
                    setRgb(p[3]);
                    return true;
                }
            }
            if (hexBox != null) {
                int bx = hexBox.getX() + hexBox.getWidth() + 10;
                if (mouseX >= bx && mouseX < bx + 10 && mouseY >= hexBox.getY() - 2 && mouseY < hexBox.getY() + 10 && before != 0) {
                    setRgb(before);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0 && dragging == 1) {
            pickWheel(mouseX, mouseY);
            return true;
        }
        if (button == 0 && dragging == 2) {
            pickSlider(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragging = 0;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private void pickWheel(double mouseX, double mouseY) {
        double dx = mouseX - (wheelX + WHEEL_SIZE / 2.0), dy = (wheelY + WHEEL_SIZE / 2.0) - mouseY;
        double h = Math.atan2(dy, dx) / (Math.PI * 2);
        if (h < 0) h += 1;
        hue = (float) h;
        saturation = (float) Mth.clamp(Math.sqrt(dx * dx + dy * dy) / (WHEEL_SIZE / 2.0 - 1), 0, 1);
        // a wheel clicked while the slider is at black would pick black whatever is clicked
        if (brightness < 0.05f) brightness = 1f;
        syncHex();
    }

    private void pickSlider(double mouseY) {
        brightness = (float) Mth.clamp(1.0 - (mouseY - wheelY) / (WHEEL_SIZE - 1), 0, 1);
        syncHex();
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            done();
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    // ---- for tests and pictures ----

    /** {left, top, width, height} of the panel. */
    public int[] panel() {
        return new int[]{left, top, PANEL_W, PANEL_H};
    }

    /** {x, y, size} of the wheel and {x, y, width, height} of the brightness slider, in that order. */
    public int[] controls() {
        return new int[]{wheelX, wheelY, WHEEL_SIZE, sliderX, wheelY, SLIDER_W, WHEEL_SIZE};
    }
}
