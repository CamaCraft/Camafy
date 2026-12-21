package net.camacraft.camafy.portal.ticket;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.camacraft.camafy.world.Dimensions;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The settings of {@code config/camafy-portals.json} ({@link DimensionTickets}): the ticket item, the dimensions where
 * lighting a portal is free, the igniters that light a frame there, and per portal kind whether it needs the ticket,
 * whether the ticket is used up and whether the frame must be prepared first. Without a ticket item nothing is gated.
 */
public final class TicketConfig {
    /** The portal kinds the patch knows. */
    public static final String NETHER = "nether", AETHER = "aether", UNDERGARDEN = "undergarden", TWILIGHT = "twilight";
    static final List<String> KINDS = List.of(NETHER, AETHER, UNDERGARDEN, TWILIGHT);
    /** Every dimension that is not of the overworld kind: the far side of every portal a player lights in the overworld. */
    static final List<String> DEFAULT_FREE = List.of("kind:nether", "kind:end", "kind:other");
    static final List<String> DEFAULT_IGNITERS = List.of("minecraft:flint_and_steel", "minecraft:fire_charge");
    /** Items of other mods that fill a Nether frame themselves, without a fire: Spelunkery's Bottle o' Dimensional Tears. */
    static final List<String> DEFAULT_OPENERS = List.of("spelunkery:portal_fluid_bottle");

    /**
     * One portal kind. {@code needsTicket}: no portal of this kind forms without the ticket where lighting isn't free.
     * {@code usedUp}: the ticket is taken when the portal forms. {@code prepared}: the frame must be prepared the way
     * its mod has it (fire in the Nether's, water in the Aether's) before the ticket opens it; false lets the ticket
     * open the bare frame as well.
     */
    public record Kind(String id, boolean needsTicket, boolean usedUp, boolean prepared) {}

    /** An item id or a tag ({@code #namespace:path}). */
    record ItemEntry(ResourceLocation id, boolean tag) {
        boolean matches(ItemStack stack) {
            if (stack.isEmpty()) return false;
            if (tag) return stack.is(TagKey.create(Registries.ITEM, id));
            return id.equals(ForgeRegistries.ITEMS.getKey(stack.getItem()));
        }

        @Override
        public String toString() {
            return (tag ? "#" : "") + id;
        }

        static ItemEntry parse(String raw, String key) {
            String text = raw.trim().toLowerCase(Locale.ROOT);
            boolean tag = text.startsWith("#");
            ResourceLocation id = ResourceLocation.tryParse(tag ? text.substring(1) : text);
            if (id == null || text.isEmpty() || (tag && text.length() == 1)) {
                throw new IllegalArgumentException(key + ": \"" + raw + "\" is no item id or #tag");
            }
            return new ItemEntry(id, tag);
        }
    }

    static final TicketConfig DEFAULTS = new TicketConfig(null, DEFAULT_FREE, entries(DEFAULT_IGNITERS, "free_igniters"),
            entries(DEFAULT_OPENERS, "other_openers"), true, true, true, defaults());

    /** The ticket, or null: nothing is gated. */
    final ItemEntry ticket;
    /** {@code free_dimensions} as written, and split: the entries that make a dimension free, and the {@code !} ones that take it out again. */
    final List<String> freeDimensions;
    final List<String> freeIn, notFreeIn;
    final List<ItemEntry> freeIgniters;
    final List<ItemEntry> otherOpeners;
    final boolean creativeFree;
    final boolean automation;
    final boolean hint;
    final Map<String, Kind> kinds;

    private TicketConfig(ItemEntry ticket, List<String> freeDimensions, List<ItemEntry> freeIgniters, List<ItemEntry> otherOpeners,
                         boolean creativeFree, boolean automation, boolean hint, Map<String, Kind> kinds) {
        this.ticket = ticket;
        this.freeDimensions = List.copyOf(freeDimensions);
        List<String> in = new ArrayList<>(), out = new ArrayList<>();
        for (String entry : freeDimensions) {
            if (entry.startsWith("!")) out.add(entry.substring(1).trim());
            else in.add(entry);
        }
        this.freeIn = List.copyOf(in);
        this.notFreeIn = List.copyOf(out);
        this.freeIgniters = List.copyOf(freeIgniters);
        this.otherOpeners = List.copyOf(otherOpeners);
        this.creativeFree = creativeFree;
        this.automation = automation;
        this.hint = hint;
        this.kinds = Collections.unmodifiableMap(kinds);
    }

    private static Map<String, Kind> defaults() {
        Map<String, Kind> map = new LinkedHashMap<>();
        for (String id : KINDS) map.put(id, new Kind(id, true, true, true));
        return map;
    }

    Kind kind(String id) {
        return kinds.get(id);
    }

    /** Whether portals of this kind are gated at all: a ticket is named and the kind needs it. */
    boolean gates(String id) {
        Kind k = kinds.get(id);
        return ticket != null && k != null && k.needsTicket();
    }

    boolean isTicket(ItemStack stack) {
        return ticket != null && ticket.matches(stack);
    }

    boolean isIgniter(ItemStack stack) {
        for (ItemEntry e : freeIgniters) if (e.matches(stack)) return true;
        return false;
    }

    /** An item of another mod that fills a Nether frame by itself ({@code other_openers}). */
    boolean isOtherOpener(ItemStack stack) {
        for (ItemEntry e : otherOpeners) if (e.matches(stack)) return true;
        return false;
    }

    /** The ticket item for a message: the item itself, or the first item of the tag; null when it names nothing loaded. */
    Item ticketItem() {
        if (ticket == null) return null;
        if (!ticket.tag()) return ForgeRegistries.ITEMS.getValue(ticket.id());
        var tags = ForgeRegistries.ITEMS.tags();
        if (tags == null) return null;
        for (Item item : tags.getTag(TagKey.create(Registries.ITEM, ticket.id()))) return item;
        return null;
    }

    static TicketConfig fromJsonText(String text) {
        JsonObject root = JsonParser.parseString(text).getAsJsonObject();
        ItemEntry ticket = null;
        if (root.has("ticket") && !root.get("ticket").isJsonNull()) {
            String raw = root.get("ticket").getAsString();
            if (!raw.isBlank()) ticket = ItemEntry.parse(raw, "ticket");
        }
        List<String> free = root.has("free_dimensions") ? strings(root, "free_dimensions") : DEFAULT_FREE;
        List<String> plain = new ArrayList<>();
        for (String entry : free) plain.add(entry.startsWith("!") ? entry.substring(1).trim() : entry);
        List<String> bad = Dimensions.invalidEntries(plain);
        if (!bad.isEmpty()) throw new IllegalArgumentException("free_dimensions: " + bad + " is no dimension id, type: or kind: entry");
        List<ItemEntry> igniters = entries(root.has("free_igniters") ? strings(root, "free_igniters") : DEFAULT_IGNITERS, "free_igniters");
        List<ItemEntry> openers = entries(root.has("other_openers") ? strings(root, "other_openers") : DEFAULT_OPENERS, "other_openers");
        boolean creativeFree = !root.has("creative_free") || root.get("creative_free").getAsBoolean();
        boolean automation = !root.has("automation") || root.get("automation").getAsBoolean();
        boolean hint = !root.has("hint") || root.get("hint").getAsBoolean();
        Map<String, Kind> kinds = defaults();
        if (root.has("portals")) {
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("portals").entrySet()) {
                String id = e.getKey().trim().toLowerCase(Locale.ROOT);
                if (id.isEmpty() || id.startsWith("_")) continue;
                if (!KINDS.contains(id)) throw new IllegalArgumentException("portals: \"" + e.getKey() + "\" is no portal kind (" + String.join(", ", KINDS) + ")");
                JsonObject o = e.getValue().getAsJsonObject();
                Kind base = kinds.get(id);
                kinds.put(id, new Kind(id,
                        o.has("needs_ticket") ? o.get("needs_ticket").getAsBoolean() : base.needsTicket(),
                        o.has("used_up") ? o.get("used_up").getAsBoolean() : base.usedUp(),
                        o.has("prepared") ? o.get("prepared").getAsBoolean() : base.prepared()));
            }
        }
        return new TicketConfig(ticket, free, igniters, openers, creativeFree, automation, hint, kinds);
    }

    private static List<String> strings(JsonObject o, String key) {
        JsonArray array = o.getAsJsonArray(key);
        List<String> out = new ArrayList<>();
        for (JsonElement e : array) {
            String s = e.getAsString().trim();
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    private static List<ItemEntry> entries(List<String> raw, String key) {
        List<ItemEntry> out = new ArrayList<>();
        for (String s : raw) out.add(ItemEntry.parse(s, key));
        return out;
    }

    @Override
    public String toString() {
        if (ticket == null) return "no ticket item: nothing is gated";
        StringBuilder gated = new StringBuilder();
        for (Kind k : kinds.values()) {
            if (!k.needsTicket()) continue;
            if (gated.length() > 0) gated.append(", ");
            gated.append(k.id()).append(k.usedUp() ? "" : " (kept)").append(k.prepared() ? "" : " (bare frame)");
        }
        return "ticket " + ticket + " for " + (gated.length() == 0 ? "no portal" : gated) + "; free in " + freeDimensions
                + ", igniters there " + freeIgniters + (creativeFree ? "" : "; creative players need it too")
                + (automation ? "" : "; no fake players");
    }

    /** The file written when there is none: no ticket, so nothing changes until a pack names one. */
    static String defaultFile() {
        return """
                {
                  "_help": "Camafy's dimension tickets (patch dimension_tickets): one item is the ticket to other dimensions. ticket: an item id or a #tag; empty = nothing is gated. A portal kind with needs_ticket forms only when its frame is prepared the way its mod has it (fire in the Nether's obsidian frame, water in the Aether's glowstone frame, the Undergarden's bare frame, the Twilight Forest's pool) and the ticket is then used on it (right click on the fire, on the frame beside the water, on the frame's bottom, on the pool's floor or rim); used_up takes the ticket when the portal forms; prepared false lets the ticket open the bare frame. The Twilight Forest's own throw takes what its item tag twilightforest:portal/activator holds: put the ticket in it. free_dimensions: where lighting needs no ticket (dimension ids, wildcards, type:<id>, kind:overworld|nether|end|other; an entry with ! in front takes a dimension out again, for a world whose ticket can be made inside it): there fire or water alone opens a portal as the mods have it, and an item of free_igniters used on an Undergarden frame or a Twilight pool lights it, so nobody is kept in a dimension by a broken return portal. other_openers: items of other mods that fill a Nether frame themselves without a fire (Spelunkery's Bottle o' Dimensional Tears): refused on a frame where the ticket is needed. creative_free: creative players need no ticket and lose none. automation: a machine's player (a deployer) may use a ticket, which is used up; a dispenser never can. hint: one action-bar line when a frame is prepared without the ticket. Portals that already exist are never touched. /portalticket status|reload.",
                  "ticket": "",
                  "free_dimensions": ["kind:nether", "kind:end", "kind:other"],
                  "free_igniters": ["minecraft:flint_and_steel", "minecraft:fire_charge"],
                  "other_openers": ["spelunkery:portal_fluid_bottle"],
                  "creative_free": true,
                  "automation": true,
                  "hint": true,
                  "portals": {
                    "nether": {"needs_ticket": true, "used_up": true, "prepared": true},
                    "aether": {"needs_ticket": true, "used_up": true, "prepared": true},
                    "undergarden": {"needs_ticket": true, "used_up": true},
                    "twilight": {"needs_ticket": true, "used_up": true}
                  }
                }
                """;
    }
}
