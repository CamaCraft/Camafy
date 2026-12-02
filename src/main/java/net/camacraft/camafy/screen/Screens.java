package net.camacraft.camafy.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;

/**
 * Builds a {@link ScreenDef} in Java: the same JSON a file holds, written through methods.
 * <pre>{@code
 * ScreenDef def = Screens.screen("vote").title(Component.literal("Vote for the map")).width(300)
 *         .body(Screens.text(Component.literal("Pick one")),
 *               Screens.choice("map", Component.literal("Map"), "castle", "harbour").style("row"),
 *               Screens.slider("rounds", Component.literal("Rounds"), 1, 9, 1, 3))
 *         .footer(Screens.button("ok", Component.literal("Vote")).style("primary").submit().close())
 *         .build();
 * ServerScreens.open(player, def, e -> {
 *     if (e.kind() == ScreenEvent.Kind.SUBMIT) vote(e.player(), e.values().option("map"), (int) e.values().number("rounds", 3));
 * });
 * }</pre>
 *
 * @since 0.1.95
 */
public final class Screens {
    private Screens() {}

    public static ScreenBuilder screen(String id) {
        return new ScreenBuilder(id);
    }

    public static El text(Component text) {
        return new El("text", null).set("text", text);
    }

    public static El text(String text) {
        return text(Component.literal(text));
    }

    public static El button(String id, Component label) {
        return new El("button", id).set("label", label);
    }

    public static El item(String id, ItemStack stack) {
        return new El("item", id).set("item", itemSpec(stack));
    }

    public static El image(String id, ResourceLocation texture, int width, int height) {
        return new El("image", id).set("texture", texture.toString()).set("width", width).set("height", height);
    }

    /** A player's face: a name or a UUID. */
    public static El head(String player) {
        return new El("head", null).set("player", player);
    }

    public static El bar(String id, double value, double max) {
        return new El("bar", id).set("value", value).set("max", max);
    }

    /** An input whose on_change runs after the typing rests {@code ms} (0.1.141; 400 without). */
    public static El input(String id, int maxLength, int pauseMs) {
        return input(id, maxLength).set("pause", pauseMs);
    }

    public static El input(String id, int maxLength) {
        return new El("input", id).set("max_length", maxLength);
    }

    /**
     * An input that takes a whole number only (0.1.117): the client's box refuses anything but digits, and the server
     * reads what a client sends as the digits in it, held to {@code min} and {@code max}. Its value is {@code value}.
     */
    public static El number(String id, long min, long max, long value) {
        int digits = Long.toString(Math.max(Math.abs(min), Math.abs(max))).length();
        return new El("input", id).set("numeric", true).set("min", min).set("max", max).set("value", Long.toString(value))
                .set("max_length", Math.max(1, Math.min(18, digits)));
    }

    public static El toggle(String id, Component label, boolean value) {
        return new El("toggle", id).set("label", label).set("value", value);
    }

    /** A choice of options by id (each shown by its id; {@link El#option} adds one with a label of its own). */
    public static El choice(String id, Component label, String... options) {
        El e = new El("choice", id).set("label", label);
        JsonArray list = new JsonArray();
        for (String o : options) list.add(o);
        e.json.add("options", list);
        return e;
    }

    public static El slider(String id, Component label, double min, double max, double step, double value) {
        return new El("slider", id).set("label", label).set("min", min).set("max", max).set("step", step).set("value", value);
    }

    public static El row(El... children) {
        return container("row", children);
    }

    public static El column(El... children) {
        return container("column", children);
    }

    public static El grid(int columns, El... children) {
        return container("grid", children).set("columns", columns);
    }

    public static El panel(Component title, El... children) {
        return container("panel", children).set("title", title);
    }

    /** A list that scrolls on its own, {@code height} GUI pixels tall. */
    public static El list(int height, El... children) {
        return container("list", children).set("height", height);
    }

    public static El tabs(El... tabs) {
        return container("tabs", tabs);
    }

    public static El tab(String id, Component label, El... children) {
        return container("tab", children).id(id).set("label", label);
    }

    public static El spacer(int height) {
        return new El("spacer", null).set("height", height);
    }

    public static El separator() {
        return new El("separator", null);
    }

    private static El container(String type, El... children) {
        El e = new El(type, null);
        JsonArray list = new JsonArray();
        for (El c : children) list.add(c.json);
        e.json.add("children", list);
        return e;
    }

    /** An item stack as a screen holds one: {@code {"id", "count", "nbt"}}. */
    public static JsonObject itemSpec(ItemStack stack) {
        JsonObject o = new JsonObject();
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        o.addProperty("id", id == null ? "minecraft:air" : id.toString());
        o.addProperty("count", Math.max(1, stack.getCount()));
        if (stack.getTag() != null && !stack.getTag().isEmpty()) o.addProperty("nbt", stack.getTag().toString());
        return o;
    }

    // ------------------------------------------------------------------ builders

    public static final class ScreenBuilder {
        private final JsonObject json = new JsonObject();
        private final JsonObject carried = new JsonObject();

        ScreenBuilder(String id) {
            json.addProperty("id", id);
        }

        public ScreenBuilder title(Component title) {
            json.add("title", ServerScreens.json(title));
            return this;
        }

        public ScreenBuilder title(String title) {
            return title(Component.literal(title));
        }

        public ScreenBuilder subtitle(Component subtitle) {
            json.add("subtitle", ServerScreens.json(subtitle));
            return this;
        }

        /** In GUI pixels (held to the window). */
        public ScreenBuilder width(int width) {
            json.addProperty("width", width);
            return this;
        }

        /** In GUI pixels; 0 (the default) is as tall as the content, up to the window. */
        public ScreenBuilder height(int height) {
            json.addProperty("height", height);
            return this;
        }

        /** Whether Escape closes it (default true). */
        public ScreenBuilder escape(boolean escape) {
            json.addProperty("escape", escape);
            return this;
        }

        /**
         * Whether the screen gets a Back button when it was opened from another screen, or reached from a carried one
         * (default true; 0.1.132). False: no Back, and the screen it was opened from is not kept.
         */
        public ScreenBuilder back(boolean back) {
            json.addProperty("back", back);
            return this;
        }

        /**
         * Whether the player may walk with the screen open where the client has InvMove (0.1.137; default false: a
         * server screen holds the player still, as a form or a shop should). A text input that has the focus holds
         * them still either way.
         */
        public ScreenBuilder walk(boolean walk) {
            json.addProperty("walk", walk);
            return this;
        }

        public ScreenBuilder accent(int argb) {
            json.addProperty("accent", argb);
            return this;
        }

        public ScreenBuilder body(El... elements) {
            JsonArray list = json.has("body") ? json.getAsJsonArray("body") : new JsonArray();
            for (El e : elements) list.add(e.json);
            json.add("body", list);
            return this;
        }

        public ScreenBuilder footer(El... elements) {
            JsonArray list = json.has("footer") ? json.getAsJsonArray("footer") : new JsonArray();
            for (El e : elements) list.add(e.json);
            json.add("footer", list);
            return this;
        }

        /** A screen carried along, for {@link El#open}. */
        public ScreenBuilder carry(ScreenBuilder screen) {
            carried.add(screen.json.get("id").getAsString(), screen.json);
            return this;
        }

        public JsonObject json() {
            JsonObject out = json.deepCopy();
            if (carried.size() > 0) out.add("screens", carried.deepCopy());
            return out;
        }

        /** @throws IllegalArgumentException with every problem, when it is not a valid screen */
        public ScreenDef build() {
            try {
                return ScreenDef.parse(json());
            } catch (ScreenDef.Invalid e) {
                throw new IllegalArgumentException("not a screen: " + e.getMessage());
            }
        }
    }

    /** An element under construction. */
    public static final class El {
        final JsonObject json = new JsonObject();

        El(String type, String id) {
            json.addProperty("type", type);
            if (id != null) json.addProperty("id", id);
        }

        public El id(String id) {
            json.addProperty("id", id);
            return this;
        }

        /** Any field: a text, a number, a boolean, a {@link Component} or JSON. */
        public El set(String key, Object value) {
            json.add(key, ServerScreens.json(value));
            return this;
        }

        public El width(int width) {
            return set("width", width);
        }

        /** The slot of the chest menu a client without Camafy sees it in. */
        public El slot(int slot) {
            return set("slot", slot);
        }

        public El tooltip(Component tooltip) {
            return set("tooltip", tooltip);
        }

        public El visible(boolean visible) {
            return set("visible", visible);
        }

        public El enabled(boolean enabled) {
            return set("enabled", enabled);
        }

        public El label(Component label) {
            return set("label", label);
        }

        public El value(Object value) {
            return set("value", value);
        }

        /** {@code normal}, {@code primary}, {@code danger} for a button; {@code cycle} or {@code row} for a choice. */
        public El style(String style) {
            return set("style", style);
        }

        public El icon(ItemStack stack) {
            return set("icon", itemSpec(stack));
        }

        public El lines(Component... lines) {
            JsonArray list = new JsonArray();
            for (Component c : lines) list.add(ServerScreens.json(c));
            json.add("lines", list);
            return this;
        }

        public El lines(List<Component> lines) {
            return lines(lines.toArray(new Component[0]));
        }

        /** Adds an option with a label of its own to a choice. */
        public El option(String id, Component label) {
            JsonArray list = json.has("options") ? json.getAsJsonArray("options") : new JsonArray();
            JsonObject o = new JsonObject();
            o.addProperty("id", id);
            o.add("label", ServerScreens.json(label));
            list.add(o);
            json.add("options", list);
            return this;
        }

        private El action(String key, JsonObject action) {
            JsonArray list = json.has(key) ? json.getAsJsonArray(key) : new JsonArray();
            list.add(action);
            json.add(key, list);
            return this;
        }

        private static JsonObject act(String type) {
            JsonObject a = new JsonObject();
            a.addProperty("type", type);
            return a;
        }

        /** Sends the screen's input values (or only those named) to the server. */
        public El submit(String... values) {
            JsonObject a = act("submit");
            if (values.length > 0) {
                JsonArray ids = new JsonArray();
                for (String v : values) ids.add(v);
                a.add("values", ids);
            }
            return action("actions", a);
        }

        public El close() {
            return action("actions", act("close"));
        }

        /** Shows a carried screen. */
        public El open(String screen) {
            JsonObject a = act("open");
            a.addProperty("screen", screen);
            return action("actions", a);
        }

        /** Runs a command as the player types it ({@code $(id)} is an input's value). */
        public El command(String command) {
            JsonObject a = act("command");
            a.addProperty("command", command);
            return action("actions", a);
        }

        /** Opens the chat with this text to finish. */
        public El suggest(String command) {
            JsonObject a = act("suggest");
            a.addProperty("command", command);
            return action("actions", a);
        }

        public El copy(String text) {
            JsonObject a = act("copy");
            a.addProperty("text", text);
            return action("actions", a);
        }

        /** Opens a web page after the client's own confirmation. */
        public El url(String url) {
            JsonObject a = act("url");
            a.addProperty("url", url);
            return action("actions", a);
        }

        public El sound(String sound) {
            JsonObject a = act("sound");
            a.addProperty("sound", sound);
            return action("actions", a);
        }

        /** An input that tells the server whenever it changes (a slider when it is let go, a text after a short pause). */
        public El submitOnChange() {
            return action("on_change", act("submit"));
        }

        public JsonObject json() {
            return json.deepCopy();
        }
    }
}
