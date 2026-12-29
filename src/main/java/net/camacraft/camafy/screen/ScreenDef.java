package net.camacraft.camafy.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A screen definition: the one data model behind every server-sent screen, read from JSON (a file of
 * {@code config/camafy/screens/}, a Game Start game file, a KubeJS script, {@code /screen show}) or built in Java with
 * {@link Screens}. Parsing checks it against the format and its limits and gives every element without an id one of
 * its own ({@code #1}, {@code #2}, ...), so the server and the client name the same element the same way.
 *
 * <p>The format (version 1), all fields optional unless marked:
 * <pre>{@code
 * {"id": "vote",                         // * the screen's name (a file's name stands in for it)
 *  "title": "Vote for the map",          // a text component: a string, or component JSON with colours, translations, clicks
 *  "subtitle": "...", "accent": "#7FA2FF",
 *  "width": 320, "height": 0,            // GUI pixels; height 0: as tall as the content, up to the window
 *  "escape": true,                       // Escape closes it
 *  "back": true,                         // a Back button where it was opened from another screen (0.1.132)
 *  "walk": false,                        // the player may walk with it open where the client has InvMove (0.1.137)
 *  "markdown": false,                    // its texts given as strings are markup: markdown, hex colours (0.1.139, ScreenText)
 *  "body": [ elements ], "footer": [ elements ],
 *  "screens": {"<id>": { a screen }}}    // carried along: an "open" action shows one without asking the server
 * }</pre>
 * Elements: {@code text}, {@code button}, {@code item}, {@code image}, {@code head}, {@code bar}, {@code input},
 * {@code toggle}, {@code choice}, {@code slider}, and the layouts {@code row}, {@code column}, {@code grid},
 * {@code panel}, {@code list} (scrolls on its own), {@code tabs} (of {@code tab}s), {@code spacer}, {@code separator}.
 * Actions: {@code submit}, {@code close}, {@code open}, {@code command}, {@code suggest}, {@code copy}, {@code url},
 * {@code sound}. A Minecraft 1.21.6 dialog ({@code "type": "minecraft:notice"} and the others) is read as well:
 * {@link #fromDialog}. {@code docs/SERVER_SCREENS.md} lists every field.
 *
 * @since 0.1.95
 */
public final class ScreenDef {
    public static final int FORMAT = 1;
    /** The most a definition may hold, as the UTF-8 JSON that is sent. */
    public static final int MAX_BYTES = 262_144;
    /** Elements across the screen and the screens it carries. */
    public static final int MAX_ELEMENTS = 1024;
    public static final int MAX_DEPTH = 12;
    public static final int MAX_SCREENS = 32;
    /** The longest text an input may be declared to take. */
    public static final int MAX_INPUT_LENGTH = 4096;
    public static final int MAX_OPTIONS = 64;
    public static final int MAX_ACTIONS = 16;
    public static final int MAX_LINES = 8;
    public static final int MAX_ID = 64;

    public static final Set<String> TYPES = Set.of("text", "button", "item", "image", "head", "bar", "input", "toggle",
            "choice", "slider", "row", "column", "grid", "panel", "list", "tabs", "tab", "spacer", "separator");
    /** The elements that hold a value the player sets and a submit sends back. */
    public static final Set<String> INPUTS = Set.of("input", "toggle", "choice", "slider");
    public static final Set<String> CONTAINERS = Set.of("row", "column", "grid", "panel", "list", "tabs", "tab");
    public static final Set<String> ACTIONS = Set.of("submit", "close", "open", "command", "suggest", "copy", "url", "sound");

    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_.:/\\-]{1," + MAX_ID + "}|#[0-9]{1,6}");
    /**
     * The key of what the server adds to a definition it sends about the way back (0.1.132): {@code {"ok": true}} (it
     * answers Back), {@code "to"} (the title of the screen this one was opened from, when there is one), {@code "at"}
     * and {@code "trail"} (the carried screen on display and the ones before it), {@code "return"} (opened again by
     * Back). Not part of the format: a definition's own is dropped.
     */
    public static final String BACK_KEY = "$back";

    private final JsonObject json;
    private final Map<String, Screen> screens;
    private final String rootId;
    private byte[] bytes;

    private ScreenDef(JsonObject json, Map<String, Screen> screens, String rootId) {
        this.json = json;
        this.screens = screens;
        this.rootId = rootId;
    }

    /** A definition that could not be read: every problem found, one a line. */
    public static final class Invalid extends Exception {
        private final List<String> problems;

        public Invalid(List<String> problems) {
            super(String.join("; ", problems));
            this.problems = List.copyOf(problems);
        }

        public List<String> problems() {
            return problems;
        }
    }

    // ------------------------------------------------------------------ reading

    public static ScreenDef parse(String json) throws Invalid {
        JsonElement e;
        try {
            if (json != null && json.length() > MAX_BYTES) throw new Invalid(List.of("the definition is longer than " + MAX_BYTES + " characters"));
            e = JsonParser.parseString(json == null ? "" : json);
        } catch (RuntimeException ex) {
            throw new Invalid(List.of("not JSON: " + ex.getMessage()));
        }
        if (e == null || !e.isJsonObject()) throw new Invalid(List.of("a screen is a JSON object"));
        return parse(e.getAsJsonObject());
    }

    /** Reads a definition (a copy of {@code source} is kept; the source is not changed). */
    public static ScreenDef parse(JsonObject source) throws Invalid {
        JsonObject root = source.deepCopy();
        if (root.has("type") && root.get("type").isJsonPrimitive()) root = fromDialog(root);
        Reader r = new Reader();
        r.rootMd = bool(root, "markdown", false);
        Map<String, Screen> screens = new LinkedHashMap<>();
        String rootId = str(root, "id", "screen");
        if (!ID.matcher(rootId).matches()) r.problem("the screen's id \"" + rootId + "\" is not 1 to 64 letters, digits or _ . : / -");
        JsonObject carried = root.has("screens") && root.get("screens").isJsonObject() ? root.getAsJsonObject("screens") : new JsonObject();
        root.remove("screens");
        screens.put(rootId, r.screen(rootId, root));
        JsonObject carriedOut = new JsonObject();
        for (Map.Entry<String, JsonElement> e : carried.entrySet()) {
            if (screens.size() >= MAX_SCREENS) {
                r.problem("more than " + MAX_SCREENS + " screens carried along");
                break;
            }
            if (!ID.matcher(e.getKey()).matches() || screens.containsKey(e.getKey())) {
                r.problem("a carried screen's id \"" + e.getKey() + "\" is not allowed, or is used twice");
                continue;
            }
            if (!e.getValue().isJsonObject()) {
                r.problem("the carried screen \"" + e.getKey() + "\" is not an object");
                continue;
            }
            JsonObject s = e.getValue().getAsJsonObject().deepCopy();
            s.remove("screens");
            s.addProperty("id", e.getKey());
            screens.put(e.getKey(), r.screen(e.getKey(), s));
            carriedOut.add(e.getKey(), screens.get(e.getKey()).json);
        }
        // an "open" names a screen that is there
        for (Screen s : screens.values()) {
            for (Element el : s.elements.values()) {
                for (JsonElement a : el.actions()) checkOpen(r, s, el, a, screens);
                for (JsonElement a : el.onChange()) checkOpen(r, s, el, a, screens);
            }
        }
        if (!r.problems.isEmpty()) throw new Invalid(r.problems);
        JsonObject out = screens.get(rootId).json;
        out.addProperty("format", FORMAT);
        if (carriedOut.size() > 0) out.add("screens", carriedOut);
        ScreenDef def = new ScreenDef(out, screens, rootId);
        if (def.bytes().length > MAX_BYTES) throw new Invalid(List.of("the definition is " + def.bytes().length + " bytes, over " + MAX_BYTES));
        return def;
    }

    private static void checkOpen(Reader r, Screen s, Element el, JsonElement a, Map<String, Screen> screens) {
        if (!a.isJsonObject()) return;
        JsonObject o = a.getAsJsonObject();
        if (!"open".equals(str(o, "type", ""))) return;
        String target = str(o, "screen", "");
        if (!screens.containsKey(target)) r.problem("element \"" + el.id + "\" of screen \"" + s.id + "\" opens \"" + target + "\", which is not carried along");
    }

    /** The definition as it is sent: normalised, every element with an id. A copy. */
    public JsonObject json() {
        return json.deepCopy();
    }

    public String id() {
        return rootId;
    }

    public Screen root() {
        return screens.get(rootId);
    }

    @Nullable
    public Screen screen(String id) {
        return screens.get(id);
    }

    public Collection<Screen> screens() {
        return Collections.unmodifiableCollection(screens.values());
    }

    /** The JSON as UTF-8 bytes (what goes over the network). */
    public byte[] bytes() {
        if (bytes == null) bytes = json.toString().getBytes(StandardCharsets.UTF_8);
        return bytes;
    }

    /** Its elements were changed in place: {@link #bytes} is worked out again. */
    void changed() {
        bytes = null;
    }

    /** Elements across every screen. */
    public int elementCount() {
        int n = 0;
        for (Screen s : screens.values()) n += s.elements.size();
        return n;
    }

    /** An independent copy (a session changes its elements as the server updates them). */
    public ScreenDef copy() {
        try {
            return parse(json);
        } catch (Invalid e) {
            throw new IllegalStateException("a parsed definition did not parse again: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ the model

    /** One screen: its JSON (live: updates change it) and its elements by id, in the order they are drawn. */
    public static final class Screen {
        public final String id;
        final JsonObject json;
        final Map<String, Element> elements = new LinkedHashMap<>();
        final List<Element> body = new ArrayList<>();
        final List<Element> footer = new ArrayList<>();

        Screen(String id, JsonObject json) {
            this.id = id;
            this.json = json;
        }

        public JsonObject json() {
            return json;
        }

        @Nullable
        public Element element(String id) {
            return elements.get(id);
        }

        public Collection<Element> elements() {
            return Collections.unmodifiableCollection(elements.values());
        }

        public List<Element> body() {
            return Collections.unmodifiableList(body);
        }

        public List<Element> footer() {
            return Collections.unmodifiableList(footer);
        }

        /** The inputs of this screen, in order. */
        public List<Element> inputs() {
            List<Element> out = new ArrayList<>();
            for (Element e : elements.values()) if (e.isInput()) out.add(e);
            return out;
        }
    }

    /** One element: its type, id, JSON (live) and children. */
    public static final class Element {
        public final String type;
        public final String id;
        final JsonObject json;
        @Nullable
        final Element parent;
        final List<Element> children = new ArrayList<>();

        Element(String type, String id, JsonObject json, @Nullable Element parent) {
            this.type = type;
            this.id = id;
            this.json = json;
            this.parent = parent;
        }

        public JsonObject json() {
            return json;
        }

        @Nullable
        public Element parent() {
            return parent;
        }

        public List<Element> children() {
            return Collections.unmodifiableList(children);
        }

        public boolean isInput() {
            return INPUTS.contains(type);
        }

        public boolean visible() {
            return bool(json, "visible", true);
        }

        public boolean enabled() {
            return bool(json, "enabled", true);
        }

        /** Visible and enabled, and so are the elements it sits in (a hidden panel hides what is in it). */
        public boolean usable() {
            for (Element e = this; e != null; e = e.parent) if (!e.visible() || !e.enabled()) return false;
            return true;
        }

        public JsonArray actions() {
            return array(json, "actions");
        }

        public JsonArray onChange() {
            return array(json, "on_change");
        }

        /** Whether one of its actions (or, for an input, its {@code on_change}) sends to the server. */
        public boolean sends(boolean change) {
            for (JsonElement a : change ? onChange() : actions()) {
                if (a.isJsonObject() && "submit".equals(str(a.getAsJsonObject(), "type", ""))) return true;
            }
            return false;
        }

        public int maxLength() {
            return (int) clamp(num(json, "max_length", 64), 1, MAX_INPUT_LENGTH);
        }

        public int lines() {
            return (int) clamp(num(json, "lines", 1), 1, 12);
        }

        /** An input that takes a whole number only (0.1.117): digits, held to its {@code min} and {@code max} where given. */
        public boolean numeric() {
            return type.equals("input") && bool(json, "numeric", false);
        }

        public double min() {
            return num(json, "min", 0);
        }

        public double max() {
            return num(json, "max", 1);
        }

        public double step() {
            return Math.max(0, num(json, "step", 0));
        }

        /** A choice's option ids, in order. */
        public List<String> options() {
            List<String> out = new ArrayList<>();
            for (JsonElement o : array(json, "options")) {
                if (o.isJsonObject()) out.add(str(o.getAsJsonObject(), "id", ""));
                else if (o.isJsonPrimitive()) out.add(o.getAsString());
            }
            return out;
        }
    }

    // ------------------------------------------------------------------ checking

    private static final class Reader {
        final List<String> problems = new ArrayList<>();
        int elements;
        int auto;
        /**
         * Texts given as strings are markup ({@link ScreenText}, 0.1.139): the root screen's {@code markdown} (the default
         * of the screens it carries), the screen's being read, and the element's being read (its own or its parent's).
         */
        boolean rootMd, screenMd, md;

        void problem(String p) {
            if (problems.size() < 40) problems.add(p);
        }

        Screen screen(String id, JsonObject json) {
            Screen s = new Screen(id, json);
            auto = 0;
            json.addProperty("id", id);
            screenMd = json.has("markdown") ? bool(json, "markdown", false) : rootMd;
            md = screenMd;
            if (screenMd) json.addProperty("markdown", true);
            else json.remove("markdown");
            component(json, "title", "screen \"" + id + "\"", false);
            if (!json.has("title")) json.addProperty("title", id);
            component(json, "subtitle", "screen \"" + id + "\"", false);
            clampInt(json, "width", 0, 1024);
            clampInt(json, "height", 0, 1024);
            if (json.has("accent")) json.addProperty("accent", colour(json.get("accent"), 0xFF7FA2FF));
            json.addProperty("escape", bool(json, "escape", true));
            if (json.has("back")) json.addProperty("back", bool(json, "back", true));
            if (json.has("walk")) json.addProperty("walk", bool(json, "walk", false));
            json.remove(BACK_KEY);   // what the server says of the way back is its own, never a definition's
            s.body.addAll(list(s, json, "body", null, 0));
            s.footer.addAll(list(s, json, "footer", null, 0));
            return s;
        }

        List<Element> list(Screen s, JsonObject owner, String key, @Nullable Element parent, int depth) {
            List<Element> out = new ArrayList<>();
            if (!owner.has(key)) return out;
            JsonElement e = owner.get(key);
            if (!e.isJsonArray()) {
                problem("\"" + key + "\" of screen \"" + s.id + "\" is not a list");
                owner.remove(key);
                return out;
            }
            JsonArray kept = new JsonArray();
            for (JsonElement item : e.getAsJsonArray()) {
                Element el = element(s, item, parent, depth);
                if (el != null) {
                    out.add(el);
                    kept.add(el.json);
                }
            }
            owner.add(key, kept);
            return out;
        }

        @Nullable
        Element element(Screen s, JsonElement e, @Nullable Element parent, int depth) {
            if (depth > MAX_DEPTH) {
                problem("screen \"" + s.id + "\" nests elements more than " + MAX_DEPTH + " deep");
                return null;
            }
            if (++elements > MAX_ELEMENTS) {
                if (elements == MAX_ELEMENTS + 1) problem("more than " + MAX_ELEMENTS + " elements");
                return null;
            }
            JsonObject o;
            if (e.isJsonPrimitive()) {   // a bare string is a line of text
                o = new JsonObject();
                o.addProperty("type", "text");
                o.add("text", e);
            } else if (e.isJsonObject()) {
                o = e.getAsJsonObject();
            } else {
                problem("an element of screen \"" + s.id + "\" is neither an object nor a text");
                return null;
            }
            String type = str(o, "type", "").toLowerCase(Locale.ROOT);
            if (type.isEmpty() && o.has("text")) type = "text";
            if (!TYPES.contains(type)) {
                problem("screen \"" + s.id + "\" has an element of type \"" + type + "\" (one of " + String.join(", ", new java.util.TreeSet<>(TYPES)) + ")");
                return null;
            }
            if ("tab".equals(type) != (parent != null && "tabs".equals(parent.type))) {
                problem("in screen \"" + s.id + "\" a tab must sit in tabs, and tabs hold only tabs");
                return null;
            }
            o.addProperty("type", type);
            String id = str(o, "id", "");
            if (id.isEmpty()) {
                do id = "#" + (++auto); while (s.elements.containsKey(id));
            } else if (!ID.matcher(id).matches()) {
                problem("the element id \"" + id + "\" of screen \"" + s.id + "\" is not 1 to 64 letters, digits or _ . : / -");
                return null;
            }
            if (s.elements.containsKey(id)) {
                problem("the element id \"" + id + "\" is used twice in screen \"" + s.id + "\"");
                return null;
            }
            o.addProperty("id", id);
            Element el = new Element(type, id, o, parent);
            s.elements.put(id, el);
            String where = "element \"" + id + "\" of screen \"" + s.id + "\"";
            boolean outerMd = md;
            if (o.has("markdown")) md = bool(o, "markdown", md);
            if (md || screenMd) o.addProperty("markdown", md);
            else o.remove("markdown");
            common(o, where);
            switch (type) {
                case "text" -> {
                    if (!o.has("text")) problem(where + " has no text");
                    component(o, "text", where, true);
                    keep(o, "align", "left", "left", "center", "right");
                    if (o.has("color")) o.addProperty("color", colour(o.get("color"), 0xFFFFFFFF));   // 0.1.139: the text's own colour
                    o.addProperty("scale", clamp(num(o, "scale", 1), 0.5, 3));
                }
                case "button" -> {
                    component(o, "label", where, true);
                    if (o.has("icon")) {
                        if (isPicture(o.get("icon"))) picture(o.getAsJsonObject("icon"), where + "'s icon");
                        else item(o, "icon", where);
                    }
                    components(o, "lines", where);
                    keep(o, "style", "normal", "normal", "primary", "danger");
                }
                case "item" -> {
                    if (!o.has("item")) problem(where + " has no item");
                    item(o, "item", where);
                    component(o, "label", where, false);
                    components(o, "lines", where);
                    clampInt(o, "size", 16, 64);
                    if (o.has("card")) o.addProperty("card", bool(o, "card", false));
                    // 0.1.152: a card's fixed rows per line (0 to 4 each), a faded item, a stripe in a colour
                    if (o.has("line_rows")) {
                        JsonArray rows = new JsonArray();
                        for (JsonElement r : array(o, "line_rows")) {
                            if (rows.size() >= MAX_LINES) break;
                            rows.add(r.isJsonPrimitive() && r.getAsJsonPrimitive().isNumber() ? (int) clamp(r.getAsDouble(), 0, 4) : 1);
                        }
                        o.add("line_rows", rows);
                    }
                    if (o.has("dim")) o.addProperty("dim", bool(o, "dim", false));
                    if (o.has("accent")) o.addProperty("accent", colour(o.get("accent"), 0xFF7FA2FF));
                }
                case "image" -> {
                    if (o.has("url")) {
                        // a picture from a link (0.1.139): drawn at the size given (32 by 32 without one), fitted
                        picture(o, where);
                        if (!o.has("width") && !o.has("height")) {
                            o.addProperty("width", 32);
                            o.addProperty("height", 32);
                        }
                    } else {
                        ResourceLocation tex = ResourceLocation.tryParse(str(o, "texture", ""));
                        if (tex == null || tex.getPath().isEmpty()) problem(where + " has no texture or url, or a texture that is no resource location");
                        if (o.has("fit")) keep(o, "fit", "stretch", "contain", "cover", "stretch");
                    }
                    for (String k : new String[] {"height", "region_width", "region_height"}) clampInt(o, k, 0, 1024);
                    for (String k : new String[] {"texture_width", "texture_height"}) clampInt(o, k, 0, 8192);
                    for (String k : new String[] {"u", "v"}) if (o.has(k)) o.addProperty(k, clamp(num(o, k, 0), 0, 8192));
                }
                case "head" -> {
                    String player = str(o, "player", "");
                    if (player.isEmpty() || player.length() > 36) problem(where + " names no player (a name or a UUID)");
                    clampInt(o, "size", 8, 64);
                    component(o, "label", where, false);
                    // 0.1.152: the account's UUID and the skin the server knows them in (Mojang's signed textures property)
                    if (o.has("uuid")) {
                        try {
                            java.util.UUID.fromString(str(o, "uuid", ""));
                        } catch (IllegalArgumentException ex) {
                            problem(where + "'s uuid is no UUID");
                        }
                    }
                    if (str(o, "textures", "").length() > 16_384 || str(o, "signature", "").length() > 2048) problem(where + "'s textures are too long");
                }
                case "bar" -> {
                    finite(o, "value", 0, where);
                    finite(o, "max", 1, where);
                    if (num(o, "max", 1) <= 0) o.addProperty("max", 1);
                    if (o.has("color")) o.addProperty("color", colour(o.get("color"), 0xFF7FA2FF));
                    component(o, "label", where, false);
                    clampInt(o, "height", 4, 24);
                }
                case "input" -> {
                    clampInt(o, "max_length", 1, MAX_INPUT_LENGTH);
                    clampInt(o, "lines", 1, 12);
                    // how long the typing rests before its on_change runs (0.1.141; 400 ms without one)
                    if (o.has("pause")) clampInt(o, "pause", 50, 2000);
                    boolean numeric = bool(o, "numeric", false);
                    o.addProperty("numeric", numeric);
                    String value = str(o, "value", "");
                    if (numeric) {
                        // a whole number (0.1.117): digits only, one line, held to min and max where they are given
                        o.addProperty("lines", 1);
                        value = value.replaceAll("[^0-9]", "");
                        if (!value.isEmpty() && (o.has("min") || o.has("max"))) {
                            long v = value.isEmpty() ? 0 : Long.parseLong(value.length() > 18 ? value.substring(0, 18) : value);
                            if (o.has("min")) v = Math.max(v, (long) num(o, "min", 0));
                            if (o.has("max")) v = Math.min(v, (long) num(o, "max", Long.MAX_VALUE));
                            value = Long.toString(v);
                        }
                        o.addProperty("value", value);
                    }
                    if (value.length() > el.maxLength()) o.addProperty("value", value.substring(0, el.maxLength()));
                    component(o, "hint", where, false);
                    component(o, "label", where, false);
                }
                case "toggle" -> {
                    o.addProperty("value", bool(o, "value", false));
                    component(o, "label", where, false);
                }
                case "choice" -> {
                    JsonArray options = new JsonArray();
                    for (JsonElement opt : array(o, "options")) {
                        JsonObject oo;
                        if (opt.isJsonPrimitive()) {
                            oo = new JsonObject();
                            oo.addProperty("id", opt.getAsString());
                        } else if (opt.isJsonObject()) {
                            oo = opt.getAsJsonObject();
                        } else {
                            continue;
                        }
                        String oid = str(oo, "id", "");
                        if (oid.isEmpty() || oid.length() > MAX_ID) {
                            problem(where + " has an option without an id, or with one over " + MAX_ID + " characters");
                            continue;
                        }
                        if (!oo.has("label")) oo.addProperty("label", oid);
                        component(oo, "label", where, false);
                        options.add(oo);
                        if (options.size() >= MAX_OPTIONS) break;
                    }
                    if (options.isEmpty()) problem(where + " has no options");
                    o.add("options", options);
                    List<String> ids = el.options();
                    if (!ids.isEmpty() && !ids.contains(str(o, "value", ""))) o.addProperty("value", ids.get(0));
                    keep(o, "style", "cycle", "cycle", "row");
                    component(o, "label", where, false);
                }
                case "slider" -> {
                    finite(o, "min", 0, where);
                    finite(o, "max", 1, where);
                    finite(o, "step", 0, where);
                    if (num(o, "max", 1) <= num(o, "min", 0)) problem(where + ": max must be above min");
                    o.addProperty("step", Math.max(0, num(o, "step", 0)));
                    finite(o, "value", num(o, "min", 0), where);
                    o.addProperty("value", snap(num(o, "value", 0), el.min(), el.max(), el.step()));
                    clampInt(o, "decimals", 0, 6);
                    component(o, "label", where, false);
                }
                case "row", "column", "grid", "panel", "list" -> {
                    clampInt(o, "gap", 0, 32);
                    if (type.equals("grid")) clampInt(o, "columns", 1, 16);
                    if (type.equals("list")) clampInt(o, "height", 20, 2000);
                    if (type.equals("row")) keep(o, "align", "stretch", "stretch", "start", "center", "end");
                    if (type.equals("panel")) component(o, "title", where, false);
                    el.children.addAll(list(s, o, "children", el, depth + 1));
                }
                case "tabs" -> {
                    if (o.has("tabs") && !o.has("children")) o.add("children", o.remove("tabs"));
                    for (JsonElement t : array(o, "children")) if (t.isJsonObject() && !t.getAsJsonObject().has("type")) t.getAsJsonObject().addProperty("type", "tab");
                    el.children.addAll(list(s, o, "children", el, depth + 1));
                    if (el.children.isEmpty()) problem(where + " has no tabs");
                }
                case "tab" -> {
                    component(o, "label", where, false);
                    el.children.addAll(list(s, o, "children", el, depth + 1));
                }
                case "spacer" -> clampInt(o, "height", 0, 256);
                default -> {
                }
            }
            actions(o, "actions", where);
            if (o.has("on_change")) {
                if (el.isInput()) actions(o, "on_change", where);
                else problem(where + " has on_change, which only inputs take");
            }
            md = outerMd;
            return el;
        }

        void common(JsonObject o, String where) {
            if (o.has("visible")) o.addProperty("visible", bool(o, "visible", true));
            if (o.has("enabled")) o.addProperty("enabled", bool(o, "enabled", true));
            component(o, "tooltip", where, false);
            clampInt(o, "width", 0, 1024);
            clampInt(o, "slot", -1, 53);
        }

        void actions(JsonObject o, String key, String where) {
            if (!o.has(key)) return;
            JsonArray list = array(o, key);
            if (list.size() > MAX_ACTIONS) problem(where + " has more than " + MAX_ACTIONS + " actions");
            JsonArray kept = new JsonArray();
            for (JsonElement a : list) {
                JsonObject act;
                if (a.isJsonPrimitive()) {   // "close", "submit"
                    act = new JsonObject();
                    act.addProperty("type", a.getAsString());
                } else if (a.isJsonObject()) {
                    act = a.getAsJsonObject();
                } else {
                    continue;
                }
                String type = str(act, "type", "").toLowerCase(Locale.ROOT);
                act.addProperty("type", type);
                switch (type) {
                    case "submit" -> {
                        if (act.has("values")) {
                            JsonArray ids = new JsonArray();
                            for (JsonElement v : array(act, "values")) if (v.isJsonPrimitive() && ids.size() < 128) ids.add(v.getAsString());
                            act.add("values", ids);
                        }
                        if (act.has("close")) act.addProperty("close", bool(act, "close", false));
                    }
                    case "close" -> {
                    }
                    case "open" -> {
                        if (str(act, "screen", "").isEmpty()) problem(where + " has an open action without a screen");
                    }
                    case "command", "suggest" -> {
                        String cmd = str(act, "command", "");
                        if (cmd.isEmpty() || cmd.length() > 256 || cmd.indexOf('\n') >= 0 || cmd.indexOf('§') >= 0) {
                            problem(where + " has a " + type + " action whose command is empty, over 256 characters, or holds a line break or a section sign");
                        }
                    }
                    case "copy" -> {
                        if (str(act, "text", "").length() > MAX_INPUT_LENGTH) problem(where + " copies a text over " + MAX_INPUT_LENGTH + " characters");
                    }
                    case "url" -> {
                        String url = str(act, "url", "");
                        String lower = url.toLowerCase(Locale.ROOT);
                        if (url.length() > 512 || !(lower.startsWith("https://") || lower.startsWith("http://"))) problem(where + " opens a URL that is not http(s), or over 512 characters");
                    }
                    case "sound" -> {
                        if (ResourceLocation.tryParse(str(act, "sound", "")) == null) problem(where + " plays a sound that is no resource location");
                        act.addProperty("volume", clamp(num(act, "volume", 1), 0, 4));
                        act.addProperty("pitch", clamp(num(act, "pitch", 1), 0.5, 2));
                    }
                    default -> {
                        problem(where + " has an action of type \"" + type + "\" (one of " + String.join(", ", new java.util.TreeSet<>(ACTIONS)) + ")");
                        continue;
                    }
                }
                kept.add(act);
                if (kept.size() >= MAX_ACTIONS) break;
            }
            o.add(key, kept);
        }

        void component(JsonObject o, String key, String where, boolean required) {
            JsonElement e = o.get(key);
            if (e == null || e.isJsonNull()) {
                if (required) o.addProperty(key, "");
                return;
            }
            if (md) {
                JsonElement rich = markup(e);
                if (rich != e) {
                    o.add(key, rich);
                    e = rich;
                }
            }
            try {
                if (Component.Serializer.fromJson(e) == null) throw new IllegalArgumentException("empty");
            } catch (RuntimeException ex) {
                problem(where + ": \"" + key + "\" is no text component (" + ex.getMessage() + ")");
                o.addProperty(key, "");
            }
        }

        void components(JsonObject o, String key, String where) {
            if (!o.has(key)) return;
            JsonArray kept = new JsonArray();
            for (JsonElement line : array(o, key)) {
                if (kept.size() >= MAX_LINES) break;
                JsonObject holder = new JsonObject();
                holder.add("l", line);
                component(holder, "l", where, true);
                kept.add(holder.get("l"));
            }
            o.add(key, kept);
        }

        /** A picture from a link or a texture: an image element, or a button's icon (0.1.139). */
        void picture(JsonObject o, String where) {
            if (o.has("url")) {
                String url = str(o, "url", "");
                if (!imageLink(url)) problem(where + " shows a picture from \"" + (url.length() > 80 ? url.substring(0, 80) + "..." : url) + "\": a link must be https, at most 512 characters, with no spaces");
            } else {
                ResourceLocation tex = ResourceLocation.tryParse(str(o, "texture", ""));
                if (tex == null || tex.getPath().isEmpty()) problem(where + " has no url, or a texture that is no resource location");
                for (String k : new String[] {"texture_width", "texture_height"}) clampInt(o, k, 0, 8192);
            }
            keep(o, "fit", "contain", "contain", "cover", "stretch");
        }

        void item(JsonObject o, String key, String where) {
            JsonElement e = o.get(key);
            JsonObject spec;
            if (e != null && e.isJsonPrimitive()) {
                spec = new JsonObject();
                spec.addProperty("id", e.getAsString());
            } else if (e != null && e.isJsonObject()) {
                spec = e.getAsJsonObject();
            } else {
                problem(where + ": \"" + key + "\" is no item");
                o.remove(key);
                return;
            }
            ResourceLocation id = ResourceLocation.tryParse(str(spec, "id", ""));
            if (id == null || !ForgeRegistries.ITEMS.containsKey(id)) problem(where + " shows the item \"" + str(spec, "id", "") + "\", which does not exist");
            spec.addProperty("count", (int) clamp(num(spec, "count", 1), 1, 99));
            String nbt = str(spec, "nbt", "");
            if (!nbt.isEmpty()) {
                if (nbt.length() > 32_768) problem(where + ": the item's nbt is over 32768 characters");
                else {
                    try {
                        TagParser.parseTag(nbt);
                    } catch (Exception ex) {
                        problem(where + ": the item's nbt can't be read (" + ex.getMessage() + ")");
                    }
                }
            }
            o.add(key, spec);
        }

        void finite(JsonObject o, String key, double fallback, String where) {
            if (!o.has(key)) {
                o.addProperty(key, fallback);
                return;
            }
            double v = num(o, key, Double.NaN);
            if (!Double.isFinite(v)) {
                problem(where + ": \"" + key + "\" is not a finite number");
                v = fallback;
            }
            o.addProperty(key, v);
        }

        static void clampInt(JsonObject o, String key, int min, int max) {
            if (!o.has(key)) return;
            double v = num(o, key, min);
            o.addProperty(key, (int) clamp(Double.isFinite(v) ? v : min, min, max));
        }

        static void keep(JsonObject o, String key, String fallback, String... allowed) {
            String v = str(o, key, fallback).toLowerCase(Locale.ROOT);
            for (String a : allowed) {
                if (a.equals(v)) {
                    o.addProperty(key, v);
                    return;
                }
            }
            o.addProperty(key, fallback);
        }
    }

    /**
     * Checks an element's JSON as an update would leave it (its children unchanged) and returns it normalised; the
     * element sits where {@code like} sits. Used by {@link ServerScreens#update} so an update can't put in what a
     * definition could not hold.
     */
    static JsonObject checkElement(Element like, JsonObject merged) throws Invalid {
        Reader r = new Reader();
        Screen scratch = new Screen("update", new JsonObject());
        Element e = r.element(scratch, merged, like.parent, 0);
        if (e == null && r.problems.isEmpty()) r.problem("the element could not be read");
        if (!r.problems.isEmpty()) throw new Invalid(r.problems);
        return e.json;
    }

    /** Checks a text component as a screen field would hold it. */
    static void checkComponent(JsonElement e, String what) throws Invalid {
        Reader r = new Reader();
        JsonObject holder = new JsonObject();
        holder.add("c", e);
        r.component(holder, "c", what, false);
        if (!r.problems.isEmpty()) throw new Invalid(r.problems);
    }

    // ------------------------------------------------------------------ vanilla dialogs

    /**
     * A Minecraft 1.21.6 dialog ({@code minecraft:notice}, {@code confirmation}, {@code multi_action},
     * {@code dialog_list} with inline dialogs) as a screen of this format: its body messages and items, its inputs
     * ({@code text}, {@code boolean}, {@code single_option}, {@code number_range}) and its buttons, whose
     * {@code run_command}, {@code suggest_command}, {@code open_url}, {@code copy_to_clipboard}, {@code show_dialog}
     * (inline) and {@code custom} / {@code dynamic/*} actions become {@code command}, {@code suggest}, {@code url},
     * {@code copy}, {@code open} and {@code submit}. A {@code $(key)} in a {@code dynamic/run_command} template is the
     * value of the input of that key, as in the game.
     */
    public static JsonObject fromDialog(JsonObject dialog) {
        JsonObject out = new JsonObject();
        JsonObject carried = new JsonObject();
        String type = str(dialog, "type", "").replace("minecraft:", "");
        out.addProperty("id", str(dialog, "id", "dialog"));
        if (dialog.has("title")) out.add("title", dialog.get("title"));
        out.addProperty("escape", bool(dialog, "can_close_with_escape", true));
        boolean closeAfter = !"none".equals(str(dialog, "after_action", "close"));
        JsonArray body = new JsonArray();
        for (JsonElement b : array(dialog, "body")) {
            if (!b.isJsonObject()) continue;
            JsonObject bo = b.getAsJsonObject();
            String bt = str(bo, "type", "").replace("minecraft:", "");
            JsonObject el = new JsonObject();
            if (bt.equals("plain_message")) {
                el.addProperty("type", "text");
                el.add("text", bo.has("contents") ? bo.get("contents") : new JsonPrimitive(""));
            } else if (bt.equals("item")) {
                el.addProperty("type", "item");
                el.add("item", bo.get("item"));
                JsonElement d = bo.get("description");
                if (d != null) el.add("label", d.isJsonObject() && d.getAsJsonObject().has("contents") ? d.getAsJsonObject().get("contents") : d);
            } else {
                continue;
            }
            body.add(el);
        }
        for (JsonElement i : array(dialog, "inputs")) {
            if (!i.isJsonObject()) continue;
            JsonObject io = i.getAsJsonObject();
            String it = str(io, "type", "").replace("minecraft:", "");
            JsonObject el = new JsonObject();
            el.addProperty("id", str(io, "key", ""));
            if (io.has("label") && bool(io, "label_visible", true)) el.add("label", io.get("label"));
            switch (it) {
                case "text" -> {
                    el.addProperty("type", "input");
                    el.addProperty("value", str(io, "initial", ""));
                    el.addProperty("max_length", (int) num(io, "max_length", 32));
                    if (io.has("multiline") && io.get("multiline").isJsonObject()) el.addProperty("lines", (int) num(io.getAsJsonObject("multiline"), "max_lines", 4));
                }
                case "boolean" -> {
                    el.addProperty("type", "toggle");
                    el.addProperty("value", bool(io, "initial", false));
                }
                case "single_option" -> {
                    el.addProperty("type", "choice");
                    JsonArray options = new JsonArray();
                    for (JsonElement opt : array(io, "options")) {
                        JsonObject oo = new JsonObject();
                        if (opt.isJsonPrimitive()) {
                            oo.addProperty("id", opt.getAsString());
                        } else if (opt.isJsonObject()) {
                            oo.addProperty("id", str(opt.getAsJsonObject(), "id", ""));
                            if (opt.getAsJsonObject().has("display")) oo.add("label", opt.getAsJsonObject().get("display"));
                            if (bool(opt.getAsJsonObject(), "initial", false)) el.addProperty("value", str(opt.getAsJsonObject(), "id", ""));
                        }
                        options.add(oo);
                    }
                    el.add("options", options);
                }
                case "number_range" -> {
                    el.addProperty("type", "slider");
                    double start = num(io, "start", 0), end = num(io, "end", 1);
                    el.addProperty("min", Math.min(start, end));
                    el.addProperty("max", Math.max(start, end));
                    if (io.has("step")) el.addProperty("step", num(io, "step", 0));
                    el.addProperty("value", num(io, "initial", (start + end) / 2));
                }
                default -> {
                    continue;
                }
            }
            body.add(el);
        }
        List<JsonObject> buttons = new ArrayList<>();
        switch (type) {
            case "notice" -> {
                JsonObject ok = dialog.has("action") && dialog.get("action").isJsonObject() ? dialog.getAsJsonObject("action") : new JsonObject();
                if (!ok.has("label")) ok.add("label", Component.Serializer.toJsonTree(Component.translatable("gui.ok")));
                buttons.add(ok);
            }
            case "confirmation" -> {
                if (dialog.has("yes") && dialog.get("yes").isJsonObject()) buttons.add(dialog.getAsJsonObject("yes"));
                if (dialog.has("no") && dialog.get("no").isJsonObject()) buttons.add(dialog.getAsJsonObject("no"));
            }
            case "multi_action" -> {
                for (JsonElement a : array(dialog, "actions")) if (a.isJsonObject()) buttons.add(a.getAsJsonObject());
            }
            case "dialog_list" -> {
                int n = 0;
                for (JsonElement d : array(dialog, "dialogs")) {
                    if (!d.isJsonObject()) continue;   // dialogs by id or tag live in the game's registry, which a server mod does not reach
                    JsonObject inner = fromDialog(d.getAsJsonObject());
                    String id = "dialog" + (++n);
                    carried.add(id, inner);
                    JsonObject b = new JsonObject();
                    JsonObject dd = d.getAsJsonObject();
                    b.add("label", dd.has("external_title") ? dd.get("external_title") : dd.has("title") ? dd.get("title") : new JsonPrimitive(id));
                    JsonObject act = new JsonObject();
                    act.addProperty("type", "camafy:open");
                    act.addProperty("screen", id);
                    b.add("action", act);
                    buttons.add(b);
                }
            }
            default -> {
            }
        }
        if (dialog.has("exit_action") && dialog.get("exit_action").isJsonObject()) buttons.add(dialog.getAsJsonObject("exit_action"));
        JsonArray grid = new JsonArray();
        int b = 0;
        for (JsonObject button : buttons) {
            JsonObject el = new JsonObject();
            el.addProperty("type", "button");
            el.addProperty("id", "button" + (++b));
            el.add("label", button.has("label") ? button.get("label") : new JsonPrimitive(""));
            if (button.has("tooltip")) el.add("tooltip", button.get("tooltip"));
            JsonArray actions = new JsonArray();
            JsonObject act = button.has("action") && button.get("action").isJsonObject() ? button.getAsJsonObject("action") : null;
            if (act != null) {
                String at = str(act, "type", "").replace("minecraft:", "");
                JsonObject a = new JsonObject();
                switch (at) {
                    case "run_command", "dynamic/run_command" -> {
                        a.addProperty("type", "command");
                        a.addProperty("command", str(act, at.equals("run_command") ? "command" : "template", ""));
                    }
                    case "suggest_command" -> {
                        a.addProperty("type", "suggest");
                        a.addProperty("command", str(act, "command", ""));
                    }
                    case "open_url" -> {
                        a.addProperty("type", "url");
                        a.addProperty("url", str(act, "url", ""));
                    }
                    case "copy_to_clipboard" -> {
                        a.addProperty("type", "copy");
                        a.addProperty("text", str(act, "value", ""));
                    }
                    case "show_dialog" -> {
                        if (act.has("dialog") && act.get("dialog").isJsonObject()) {
                            String id = "dialog" + (carried.size() + 1);
                            carried.add(id, fromDialog(act.getAsJsonObject("dialog")));
                            a.addProperty("type", "open");
                            a.addProperty("screen", id);
                        } else {
                            a = null;
                        }
                    }
                    case "camafy:open" -> {
                        a.addProperty("type", "open");
                        a.addProperty("screen", str(act, "screen", ""));
                    }
                    case "custom", "dynamic/custom" -> a.addProperty("type", "submit");
                    default -> a = null;
                }
                if (a != null) actions.add(a);
            }
            boolean opens = !actions.isEmpty() && "open".equals(str(actions.get(0).getAsJsonObject(), "type", ""));
            if (closeAfter && !opens) actions.add("close");
            el.add("actions", actions);
            if (button.has("width")) el.addProperty("width", (int) num(button, "width", 150));
            grid.add(el);
        }
        if (grid.size() > 0) {
            JsonObject g = new JsonObject();
            g.addProperty("type", "grid");
            g.addProperty("columns", type.equals("multi_action") || type.equals("dialog_list") ? (int) clamp(num(dialog, "columns", 2), 1, 16) : Math.max(1, grid.size()));
            g.add("children", grid);
            if (type.equals("notice") || type.equals("confirmation")) out.add("footer", array1(g));
            else body.add(g);
        }
        out.add("body", body);
        if (carried.size() > 0) out.add("screens", carried);
        return out;
    }

    private static JsonArray array1(JsonElement e) {
        JsonArray a = new JsonArray();
        a.add(e);
        return a;
    }

    /** Whether a screen shows a Back button where there is somewhere to go back to ({@code "back"}, default true; 0.1.132). */
    public static boolean backAllowed(@Nullable Screen screen) {
        return screen != null && bool(screen.json, "back", true);
    }

    /**
     * Whether the player may walk with a screen open where the client has InvMove ({@code "walk"}, default false;
     * 0.1.137): a server screen is a menu, a form or a shop, and holds the player still unless it says otherwise.
     */
    public static boolean walkAllowed(@Nullable Screen screen) {
        return screen != null && bool(screen.json, "walk", false);
    }

    // ------------------------------------------------------------------ rich text and pictures (0.1.139)

    /**
     * A text field's value as rich text, when it is markup ({@link ScreenText#markupOf}: a string, or Game Start's
     * plain coloured literal): the finished component's JSON; anything else as it is (the same instance).
     */
    public static JsonElement markup(@Nullable JsonElement e) {
        String src = ScreenText.markupOf(e);
        if (src == null) return e;
        return Component.Serializer.toJsonTree(ScreenText.parse(src));
    }

    /** Whether a screen's or an element's texts are read as markup ({@code "markdown": true}). */
    public static boolean markdown(@Nullable JsonObject o) {
        return bool(o, "markdown", false);
    }

    /**
     * Whether a picture may be fetched from {@code url}: https, at most 512 characters, no spaces or control
     * characters, a host. {@code -Dcamafy.screenImagesAllowLocalHttp=true} (tests only) also lets
     * {@code http://127.0.0.1:<port>/} and {@code http://localhost:<port>/} through.
     */
    public static boolean imageLink(@Nullable String url) {
        if (url == null || url.isEmpty() || url.length() > 512) return false;
        for (int i = 0; i < url.length(); i++) if (url.charAt(i) <= ' ' || url.charAt(i) == 0x7F) return false;
        String lower = url.toLowerCase(Locale.ROOT);
        boolean ok = lower.startsWith("https://") || Boolean.getBoolean("camafy.screenImagesAllowLocalHttp")
                && (lower.startsWith("http://127.0.0.1:") || lower.startsWith("http://localhost:"));
        if (!ok) return false;
        try {
            java.net.URI uri = new java.net.URI(url);
            return uri.getHost() != null && !uri.getHost().isEmpty();
        } catch (java.net.URISyntaxException e) {
            return false;
        }
    }

    /** Whether a button's {@code icon} is a picture ({@code {"url": ...}} or {@code {"texture": ...}}) rather than an item. */
    public static boolean isPicture(@Nullable JsonElement icon) {
        return icon != null && icon.isJsonObject() && (icon.getAsJsonObject().has("url") || icon.getAsJsonObject().has("texture"));
    }

    // ------------------------------------------------------------------ helpers (both sides)

    static String str(@Nullable JsonObject o, String key, String fallback) {
        JsonElement e = o == null ? null : o.get(key);
        if (e == null || e.isJsonNull()) return fallback;
        return e.isJsonPrimitive() ? e.getAsString() : e.toString();
    }

    static double num(@Nullable JsonObject o, String key, double fallback) {
        JsonElement e = o == null ? null : o.get(key);
        if (e == null || !e.isJsonPrimitive()) return fallback;
        try {
            return e.getAsJsonPrimitive().isNumber() ? e.getAsDouble() : Double.parseDouble(e.getAsString().trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    static boolean bool(@Nullable JsonObject o, String key, boolean fallback) {
        JsonElement e = o == null ? null : o.get(key);
        if (e == null || !e.isJsonPrimitive()) return fallback;
        if (e.getAsJsonPrimitive().isBoolean()) return e.getAsBoolean();
        String s = e.getAsString().trim().toLowerCase(Locale.ROOT);
        return s.equals("true") || s.equals("1") || s.equals("yes");
    }

    static JsonArray array(@Nullable JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        if (e == null || e.isJsonNull()) return new JsonArray();
        if (e.isJsonArray()) return e.getAsJsonArray();
        JsonArray one = new JsonArray();
        one.add(e);
        return one;
    }

    static double clamp(double v, double min, double max) {
        return v < min ? min : Math.min(v, max);
    }

    /** A slider's value held to its range and, when it has one, its step from the minimum. */
    public static double snap(double value, double min, double max, double step) {
        double v = clamp(value, min, max);
        if (step > 0) v = clamp(min + Math.round((v - min) / step) * step, min, max);
        return v;
    }

    /**
     * A colour as ARGB: {@code "#RRGGBB"}, {@code "#AARRGGBB"}, a colour's name ({@code "gold"}), or a number;
     * {@code fallback} for anything else.
     */
    public static int colour(@Nullable JsonElement e, int fallback) {
        if (e == null || !e.isJsonPrimitive()) return fallback;
        if (e.getAsJsonPrimitive().isNumber()) {
            int v = e.getAsInt();
            return (v & 0xFF000000) == 0 ? v | 0xFF000000 : v;
        }
        String s = e.getAsString().trim();
        try {
            if (s.startsWith("#")) {
                long v = Long.parseLong(s.substring(1), 16);
                return s.length() <= 7 ? (int) (v | 0xFF000000L) : (int) v;
            }
        } catch (NumberFormatException ex) {
            return fallback;
        }
        ChatFormatting f = ChatFormatting.getByName(s.toLowerCase(Locale.ROOT));
        return f != null && f.getColor() != null ? 0xFF000000 | f.getColor() : fallback;
    }
}
