package net.camacraft.camafy.client.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.screen.ScreenDef;
import net.camacraft.camafy.screen.ScreenNet;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The client half of {@code camafy:screen}: opens the screens the server sends ({@link ServerScreenView}), applies
 * its updates and closes. A definition is read with the same {@link ScreenDef} the server wrote it with; one that
 * does not read (a newer format) is not shown and the server is told it closed. Nothing is kept between sessions or
 * past a disconnect.
 */
public final class ServerScreenClient {
    @Nullable
    static ServerScreenView view;
    static int opened, updates, events, closes, commands, backs;

    private ServerScreenClient() {}

    /** Called once from {@code CamafyClient}. */
    public static void init(IEventBus forge) {
        forge.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            view = null;
            ServerScreenView.forgetLooks();
        });
    }

    public static void onOpen(int session, int version, byte[] json) {
        Minecraft mc = Minecraft.getInstance();
        ScreenDef def;
        JsonObject back = null;
        try {
            JsonElement raw = JsonParser.parseString(new String(json, StandardCharsets.UTF_8));
            if (raw != null && raw.isJsonObject() && raw.getAsJsonObject().get(ScreenDef.BACK_KEY) instanceof JsonObject b) {
                back = b;   // the way back, as the server keeps it (0.1.132); a server before it sends none
            }
            def = raw != null && raw.isJsonObject() ? ScreenDef.parse(raw.getAsJsonObject()) : ScreenDef.parse(new String(json, StandardCharsets.UTF_8));
        } catch (ScreenDef.Invalid | RuntimeException e) {
            LogOnce.warn(Camafy.LOGGER, "camafy:screen/client/read", "[Camafy] a screen from the server could not be read: {}", e.getMessage());
            ScreenNet.NET.toServer(new ScreenNet.Closed(session));
            return;
        }
        opened++;
        ServerScreenView current = view;
        if (current != null && mc.screen == current && !current.ended) {
            current.replace(session, version, def, back);
            return;
        }
        if (current != null) current.quiet();
        ServerScreenView next = new ServerScreenView(session, version, def, back);
        view = next;
        mc.setScreen(next);
    }

    public static void onUpdate(int session, int version, byte[] json) {
        ServerScreenView v = view;
        if (v == null || v.session != session || v.ended) return;
        try {
            JsonElement changes = JsonParser.parseString(new String(json, StandardCharsets.UTF_8));
            if (!changes.isJsonArray()) return;
            updates++;
            v.applyUpdate(version, (JsonArray) changes);
        } catch (RuntimeException e) {
            LogOnce.warn(Camafy.LOGGER, "camafy:screen/client/update", "[Camafy] an update of a screen from the server could not be read: {}", e.toString());
        }
    }

    public static void onClose(int session) {
        ServerScreenView v = view;
        if (v == null || v.session != session) return;
        view = null;
        v.endByServer();
    }

    /** Whether a screen of the server is open on this client. */
    public static boolean isOpen() {
        Minecraft mc = Minecraft.getInstance();
        return view != null && mc.screen == view && !view.ended;
    }

    /**
     * What the open screen holds, for tests: {@code open}, its session, version, screen and root id, title, panel
     * rectangle, each element's type, texts, values, visibility, and each control's rectangle
     * ({@code widget.<key> = x y w h}); the counts of what the client did.
     */
    public static Map<String, String> snapshot() {
        Map<String, String> out = new LinkedHashMap<>();
        out.put("open", String.valueOf(isOpen()));
        out.put("opened", String.valueOf(opened));
        out.put("updates", String.valueOf(updates));
        out.put("events", String.valueOf(events));
        out.put("closes", String.valueOf(closes));
        out.put("commands", String.valueOf(commands));
        out.put("backs", String.valueOf(backs));
        for (Map.Entry<String, String> p : LinkImages.snapshot().entrySet()) out.put("picture." + p.getKey(), p.getValue());
        if (isOpen()) out.putAll(view.snapshot());
        out.put("texts.read", String.valueOf(ServerScreenView.textsRead));   // 0.1.139: text fields read (not per frame), after the view's own reads above
        return out;
    }
}
