package net.camacraft.camafy.enchant;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.command.CamafyCommands;
import net.camacraft.camafy.config.ConfigUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Enchantment control: the rules of {@code config/camafy-enchantments.json} ({@link EnchantRules}) for every
 * enchantment of the pack, whichever mod registered it. A rule can disable an enchantment, lower its maximum level,
 * shut it out of a source (the table, trades, loot, the anvil), put it in a group of mutually exclusive ones, and set
 * its weight when the table and loot pick at random. The answers reach:
 * <ul>
 * <li>the table and every random pick ({@code EnchantmentHelper.getAvailableEnchantmentResults}, with the source told
 * by the caller: {@code EnchantmentMenu.getEnchantmentList}, which Easy Magic's table calls too, for the table; a
 * villager's enchanted-tool offer for trades; everything else is loot);</li>
 * <li>compatibility ({@code Enchantment.isCompatibleWith}, final in vanilla, so every mod's table and anvil asks it);</li>
 * <li>an anvil's result (vanilla's and Easy Anvils', at the moment it is set: {@link EnchantSanitizer#anvil});</li>
 * <li>trades (offers drawn again when theirs is shut out) and loot (every roll as Forge hands it back, after every mod's loot modifiers);</li>
 * <li>{@code /enchant}; enchanted books in JEI and the creative tabs (through the item bans' hiding);</li>
 * <li>items players already hold, when {@code "existing": "remove"} (the default): a disabled enchantment is taken
 * off and a level above a {@code max_level} rule that lowers its maximum is lowered to the rule's (since 0.1.158 a level
 * above the enchantment's own maximum that no rule lowers is kept: {@code /enchant} sets up to 255), at login and
 * every five seconds; a book left with nothing becomes a book.</li>
 * </ul>
 * Synced to clients ({@code camafy:enchantments}) so an anvil's preview and JEI agree with the server. Switch: {@code
 * [enchantments] enabled} in camafy-common.toml, or {@code -Dcamafy.enchantControl=false} for a run.
 *
 * @since 0.1.109
 */
public final class EnchantControl {
    public static final String FILE = "camafy-enchantments.json";
    private static final int SWEEP_TICKS = 100;
    private static final String DEFAULT_FILE = """
            {
              "_help": "Camafy's enchantment control. rules: {enchantment: id | mod:* | #tag | pattern, disabled, max_level (lowers only), table, trades, loot, anvil (false shuts a source), weight, reason}; exclusive: [{name, enchantments: [...]}] (an item carries one of a group); existing: remove (disabled ones taken off held items, levels above a max_level rule lowered to it) or keep. /enchantments info|list|reload|sweep.",
              "existing": "remove",
              "rules": [],
              "exclusive": []
            }
            """;

    static ForgeConfigSpec.BooleanValue ENABLED;
    private static volatile EnchantRules rules = EnchantRules.EMPTY;
    private static volatile Map<Enchantment, EnchantRules.Setting> cache;
    private static volatile boolean hidesAnything;
    private static volatile boolean suspended;
    private static final ThreadLocal<EnchantSource> SOURCE = new ThreadLocal<>();
    private static String lastError = "";
    private static boolean loaded;

    private EnchantControl() {
    }

    // ---- config ---------------------------------------------------------------------------------------------------

    /** The {@code [enchantments]} section of camafy-common.toml. */
    public static void defineConfig(ForgeConfigSpec.Builder b) {
        b.comment("Enchantment control (enchant.EnchantControl): config/camafy-enchantments.json disables enchantments, lowers",
                "their maximum level, shuts them out of the table, trades, loot or the anvil, groups overlapping ones so an item",
                "carries one of them, and sets their weight in random picks; /enchantments info|list|reload|sweep (level 3).").push("enchantments");
        ENABLED = b.comment("Off: every enchantment as its mod made it, the file is not read.").define("enabled", true);
        b.pop();
    }

    public static boolean enabled() {
        if (suspended || "false".equals(System.getProperty("camafy.enchantControl"))) return false;
        return ConfigUtil.getOr(ENABLED, true);
    }

    /** Whether any rule is in force (the module on and the file not empty). */
    public static boolean active() {
        return enabled() && !rules.isEmpty();
    }

    /** For tests: the module answers nothing while suspended, whatever the file says. */
    public static void setSuspended(boolean value) {
        suspended = value;
    }

    public static EnchantRules rules() {
        return rules;
    }

    public static String lastError() {
        return lastError;
    }

    // ---- answers --------------------------------------------------------------------------------------------------

    /** What the rules come to for this enchantment ({@code Setting.NONE} when nothing applies). */
    public static EnchantRules.Setting setting(@Nullable Enchantment enchantment) {
        if (enchantment == null || !active()) return EnchantRules.Setting.NONE;
        Map<Enchantment, EnchantRules.Setting> map = cache;
        if (map == null) map = rebuild();
        return map.getOrDefault(enchantment, EnchantRules.Setting.NONE);
    }

    private static synchronized Map<Enchantment, EnchantRules.Setting> rebuild() {
        if (cache != null) return cache;
        Map<Enchantment, EnchantRules.Setting> map = new IdentityHashMap<>();
        boolean hides = false;
        EnchantRules r = rules;
        for (Enchantment e : BuiltInRegistries.ENCHANTMENT) {
            EnchantRules.Setting s = r.resolve(e);
            if (s == EnchantRules.Setting.NONE) continue;
            map.put(e, s);
            if (s.disabled() || s.noSource() || (s.maxLevel() != null && s.maxLevel() < e.getMaxLevel())) hides = true;
        }
        hidesAnything = hides;
        cache = map;
        return map;
    }

    /** Whether this enchantment may come from that source (false when disabled). */
    public static boolean allowed(Enchantment enchantment, EnchantSource source) {
        return setting(enchantment).allowedFrom(source);
    }

    public static boolean disabled(Enchantment enchantment) {
        return setting(enchantment).disabled();
    }

    /** The highest level this enchantment may have: its mod's maximum, or a rule's lower one. */
    public static int cap(Enchantment enchantment) {
        int own = enchantment.getMaxLevel();
        Integer max = setting(enchantment).maxLevel();
        return max == null ? own : Math.max(1, Math.min(own, max));
    }

    /**
     * The level a {@code max_level} rule holds this enchantment to where it lowers the enchantment's own maximum; 0 when
     * no rule does (0.1.158). What players already hold is lowered to this, never to the enchantment's own maximum: a
     * level above that is staff's ({@code /enchant} sets up to 255) or another mod's, and no rule of the file says it.
     */
    public static int ruleCap(Enchantment enchantment) {
        Integer max = setting(enchantment).maxLevel();
        if (max == null) return 0;
        int capped = Math.max(1, max);
        return capped < enchantment.getMaxLevel() ? capped : 0;
    }

    /** Whether two different enchantments share an exclusive group. */
    public static boolean exclusive(Enchantment a, Enchantment b) {
        if (a == b || !active()) return false;
        var ga = setting(a).groups();
        if (ga.isEmpty()) return false;
        for (String g : setting(b).groups()) if (ga.contains(g)) return true;
        return false;
    }

    /** A random pick's weight for this enchantment, or 0 to keep its rarity's. */
    public static int weight(Enchantment enchantment) {
        Integer w = setting(enchantment).weight();
        return w == null ? 0 : w;
    }

    /**
     * Whether this stack is an enchanted book JEI and the creative tabs leave out: one that holds a disabled
     * enchantment, one that no source gives as a book, or a level above its cap.
     */
    public static boolean hidesStack(@Nullable ItemStack stack) {
        if (stack == null || !stack.is(Items.ENCHANTED_BOOK) || !active()) return false;
        if (cache == null) rebuild();
        if (!hidesAnything) return false;
        for (Map.Entry<Enchantment, Integer> e : EnchantmentHelper.getEnchantments(stack).entrySet()) {
            EnchantRules.Setting s = setting(e.getKey());
            if (s.disabled() || s.noSource() || e.getValue() > cap(e.getKey())) return true;
        }
        return false;
    }

    /** Whether any book is left out at all (so the hiding passes can skip their walk). */
    public static boolean hidesAnything() {
        if (!active()) return false;
        if (cache == null) rebuild();
        return hidesAnything;
    }

    // ---- where a pick comes from ----------------------------------------------------------------------------------

    /** The source of the pick being made on this thread: what a caller said, else loot. */
    public static EnchantSource source() {
        EnchantSource s = SOURCE.get();
        return s == null ? EnchantSource.LOOT : s;
    }

    /** Marks this thread's picks as coming from {@code source} until {@link #leave}; returns what was there. */
    public static @Nullable EnchantSource enter(EnchantSource source) {
        EnchantSource before = SOURCE.get();
        SOURCE.set(source);
        return before;
    }

    public static void leave(@Nullable EnchantSource before) {
        if (before == null) SOURCE.remove();
        else SOURCE.set(before);
    }

    public static <T> T withSource(EnchantSource source, Supplier<T> body) {
        EnchantSource before = enter(source);
        try {
            return body.get();
        } finally {
            leave(before);
        }
    }

    // ---- the file -------------------------------------------------------------------------------------------------

    public static Path path() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE);
    }

    /** Reads the file (writing the empty default when there is none) and puts it in force; the result for a command. */
    public static synchronized String reload(@Nullable MinecraftServer server) {
        Path file = path();
        try {
            if (!Files.exists(file)) Files.writeString(file, DEFAULT_FILE, StandardCharsets.UTF_8);
            EnchantRules read = EnchantRules.fromJsonText(Files.readString(file, StandardCharsets.UTF_8));
            lastError = "";
            set(read, server);
            loaded = true;
            Camafy.LOGGER.info("[Camafy] enchantments: {} from {}", read, file.getFileName());
            return "";
        } catch (IOException | RuntimeException e) {
            lastError = e.getMessage() == null ? e.toString() : e.getMessage();
            Camafy.LOGGER.warn("[Camafy] enchantments: {} couldn't be read, the rules in force stay: {}", file.getFileName(), lastError);
            return lastError;
        }
    }

    /** Puts these rules in force on this side (and sends them to every client when a server is given). */
    public static void set(EnchantRules next, @Nullable MinecraftServer server) {
        rules = next == null ? EnchantRules.EMPTY : next;
        cache = null;
        if (server != null) EnchantSync.sendAll(server);
    }

    /** The rules a server sent, on a client (a single-player client shares its server's). */
    public static void setFromServer(EnchantRules next) {
        rules = next == null ? EnchantRules.EMPTY : next;
        cache = null;
    }

    static void invalidate() {
        cache = null;
    }

    // ---- what players already have -------------------------------------------------------------------------------

    /** Applies the rules to everything a player carries (and their ender chest at login); how many items changed. */
    public static int sweep(ServerPlayer player, boolean enderChest) {
        if (!active() || !rules.removeFromExisting) return 0;
        int changed = sweep(player.getInventory());
        if (enderChest) changed += sweep(player.getEnderChestInventory());
        if (changed > 0) {
            player.displayClientMessage(Component.literal("An enchantment this server no longer allows was taken off or lowered on "
                    + changed + (changed == 1 ? " item." : " items.")), true);
        }
        return changed;
    }

    private static int sweep(Container container) {
        int changed = 0;
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (stack.isEmpty() || !(stack.isEnchanted() || stack.is(Items.ENCHANTED_BOOK))) continue;
            ItemStack fixed = EnchantSanitizer.existing(stack);
            if (fixed != stack) {
                container.setItem(i, fixed);
                changed++;
            }
        }
        if (changed > 0 && container instanceof Inventory inv) inv.setChanged();
        return changed;
    }

    // ---- lifecycle ------------------------------------------------------------------------------------------------

    public static void init(IEventBus forge) {
        EnchantSync.init();
        CamafyCommands.add("enchantments", "enchantment control: info <enchantment>, list, reload, sweep");
        forge.addListener((AddReloadListenerEvent e) -> e.addListener(new SimplePreparableReloadListener<Void>() {
            @Override
            protected Void prepare(ResourceManager resources, ProfilerFiller profiler) {
                return null;
            }

            @Override
            protected void apply(Void nothing, ResourceManager resources, ProfilerFiller profiler) {
                EnchantControl.reload(ServerLifecycleHooks.getCurrentServer()); // re-read on /reload and at a world's data-pack load
            }
        }));
        forge.addListener((ServerAboutToStartEvent e) -> {
            if (!loaded) reload(null);
        });
        forge.addListener((TagsUpdatedEvent e) -> invalidate()); // a #tag rule follows the tags in force
        forge.addListener((RegisterCommandsEvent e) -> EnchantCommand.register(e.getDispatcher(), e.getBuildContext()));
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (!(e.getEntity() instanceof ServerPlayer player)) return;
            EnchantSync.send(player);
            sweep(player, true);
        });
        forge.addListener((TickEvent.PlayerTickEvent e) -> {
            if (e.phase != TickEvent.Phase.END || !(e.player instanceof ServerPlayer player)) return;
            if ((player.tickCount + player.getId()) % SWEEP_TICKS != 0) return;
            sweep(player, false);
        });
    }

    /** One enchantment's settings as text (the command and the harness read it). */
    public static String describe(Enchantment e) {
        ResourceLocation id = BuiltInRegistries.ENCHANTMENT.getKey(e);
        EnchantRules.Setting s = setting(e);
        StringBuilder b = new StringBuilder();
        b.append(id).append(": max level ").append(e.getMaxLevel());
        if (s.maxLevel() != null) b.append(" (capped at ").append(cap(e)).append(")");
        b.append(", ").append(e.getRarity().name().toLowerCase()).append(", ").append(e.category.name().toLowerCase());
        if (e.isTreasureOnly()) b.append(", treasure");
        if (e.isCurse()) b.append(", curse");
        if (!e.isDiscoverable()) b.append(", not discoverable");
        if (!e.isTradeable()) b.append(", not tradeable");
        if (s.disabled()) b.append("; DISABLED");
        else {
            StringBuilder shut = new StringBuilder();
            for (EnchantSource src : EnchantSource.values()) if (!s.allowedFrom(src)) shut.append(shut.isEmpty() ? "" : ", ").append(src.key);
            if (!shut.isEmpty()) b.append("; not from ").append(shut);
        }
        if (!s.groups().isEmpty()) b.append("; exclusive in ").append(String.join(", ", s.groups()));
        if (s.weight() != null) b.append("; weight ").append(s.weight()).append(" (rarity ").append(e.getRarity().getWeight()).append(")");
        if (!s.reason().isEmpty()) b.append(" - ").append(s.reason());
        return b.toString();
    }
}
