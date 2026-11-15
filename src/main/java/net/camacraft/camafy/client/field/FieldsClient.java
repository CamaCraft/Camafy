package net.camacraft.camafy.client.field;

import net.camacraft.camafy.client.gui.hud.HudOverlays;
import net.camacraft.camafy.field.Field;
import net.camacraft.camafy.field.FieldConfig;
import net.camacraft.camafy.field.FieldNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The client half of {@code camafy:field} ({@link net.camacraft.camafy.field.Fields}): the fields the server has shown
 * this client, kept until it hides them, sends the whole set again (a change of world) or the player logs out. The
 * wall is drawn by {@link FieldRenderer}, the screen tint by {@link FieldTint}; nothing here sends anything back.
 *
 * <p>Costs nothing until a server sends a field (one empty-map check per frame). Client thread only.
 *
 * @since 0.1.100
 */
public final class FieldsClient {
    static final Map<String, Field> FIELDS = new LinkedHashMap<>();
    private static int received;

    private FieldsClient() {}

    /** Called once from {@code CamafyClient.init}. */
    public static void init(IEventBus forge, IEventBus mod) {
        forge.addListener((ClientPlayerNetworkEvent.LoggingIn e) -> FIELDS.clear());
        forge.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> FIELDS.clear());
        forge.addListener(FieldRenderer::onRenderStage);
        mod.addListener((RegisterGuiOverlaysEvent e) -> HudOverlays.above(e, VanillaGuiOverlay.VIGNETTE, "field_tint", FieldTint::render));
    }

    /** Whether fields are drawn on this client ({@code [fields] enabled}, {@code -Dcamafy.fields}). */
    static boolean enabled() {
        return FieldConfig.enabled();
    }

    // ------------------------------------------------------------------ messages

    public static void onShow(Field field) {
        received++;
        if (field.id().isEmpty()) return;
        if (!FIELDS.containsKey(field.id()) && FIELDS.size() >= FieldNet.MAX_FIELDS) return;
        FIELDS.put(field.id(), field);
    }

    public static void onHide(String id) {
        received++;
        FIELDS.remove(id);
    }

    public static void onReplace(List<Field> fields) {
        received++;
        FIELDS.clear();
        for (Field f : fields) {
            if (!f.id().isEmpty() && FIELDS.size() < FieldNet.MAX_FIELDS) FIELDS.put(f.id(), f);
        }
    }

    // ------------------------------------------------------------------ reading

    /** The fields of the world the client is in. */
    static List<Field> here(ClientLevel level) {
        if (FIELDS.isEmpty()) return List.of();
        String dim = level.dimension().location().toString();
        List<Field> out = new ArrayList<>(FIELDS.size());
        for (Field f : FIELDS.values()) if (f.dimension().equals(dim)) out.add(f);
        return out;
    }

    /** Every field the client holds now, in every world. */
    public static List<Field> all() {
        return new ArrayList<>(FIELDS.values());
    }

    /**
     * For the harness: what the client holds and what it drew last ({@code fields}, {@code here}, {@code received},
     * {@code field.<id>} as "kind x z halfX halfZ", {@code field.<id>.moving}, the renderer's {@code columns},
     * {@code sheetQuads}, {@code stripeQuads}, {@code drawMicros}, {@code target}, {@code frames},
     * and the tint's {@code tint}, {@code tintWant}, {@code tintColor}).
     */
    public static Map<String, String> snapshot() {
        Map<String, String> out = new LinkedHashMap<>();
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        out.put("fields", String.valueOf(FIELDS.size()));
        out.put("received", String.valueOf(received));
        out.put("enabled", String.valueOf(enabled()));
        if (level != null) {
            double time = level.getGameTime();
            List<Field> here = here(level);
            out.put("here", String.valueOf(here.size()));
            for (Field f : FIELDS.values()) {
                Field.Shape s = f.shapeAt(time);
                out.put("field." + f.id(), String.format(Locale.ROOT, "%s %.2f %.2f %.2f %.2f", s.kind(), s.x(), s.z(), s.halfX(), s.halfZ()));
                out.put("field." + f.id() + ".moving", String.valueOf(f.move() != null && time < f.settlesAt()));
                out.put("field." + f.id() + ".color", String.format(Locale.ROOT, "%08X", f.color()));
            }
        }
        FieldRenderer.snapshot(out);
        FieldTint.snapshot(out);
        return out;
    }
}
