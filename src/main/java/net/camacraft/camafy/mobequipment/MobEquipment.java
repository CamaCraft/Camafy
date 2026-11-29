package net.camacraft.camafy.mobequipment;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.command.CamafyCommands;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;

/**
 * What mobs spawn wearing and holding (0.1.134, patch {@code mob_equipment}): staff deny or replace the items a mob is
 * given as it spawns, by rules in {@code config/camafy-mobequipment.json} ({@link MobEquipmentRules}; {@code /mobequipment
 * list|reload|test}, also under {@code /camafy}). For the pack: Caverns and Chasms' copper armour and tools, which the
 * pack retired for Vanilla Backport's, are replaced by those while its silver ones stay.
 *
 * <p><b>When.</b> Once per mob, after its spawn is finalized with its own equipment in (a zombie's or a skeleton's
 * weapon included, which their own {@code finalizeSpawn} adds after the shared part). The mob is noted at the head of
 * {@code Mob.finalizeSpawn}, which every vanilla mob's override reaches through {@code super}, and done as it is put into
 * the world right after: {@code ServerLevel.addFreshEntity} (natural spawning, monster spawners, spawn eggs,
 * {@code /summon}, raids, patrols, phantoms, reinforcements), {@code WorldGenRegion.addFreshEntity} (mobs that
 * structures place as they generate), or at the latest at the end of its world's tick (a mod that adds it first and
 * finalizes after). Forge's {@code ForgeEventFactory.onFinalizeSpawn}, which its coremod puts in place of vanilla's
 * calls, would be the natural place, but a mixin into it is never applied in the pack.
 * Never on an entity joining a world otherwise and never on a world's load: mobs already in a saved world keep what
 * they have, and so does gear a mod gives later from its own events (Majrusz's Progressive Difficulty's). With no rules
 * the hooks read one field and return. A replacement keeps the count, the NBT (enchantments, a name, trims) and the
 * slot's drop chance, and its wear in proportion to the old item's.
 */
public final class MobEquipment {
    public static final String PATCH = "mob_equipment";
    public static final String FILE = "camafy-mobequipment.json";

    private static volatile MobEquipmentRules current = MobEquipmentRules.EMPTY;
    /** Whether there are rules to apply (read by every hook first). */
    private static volatile boolean active;
    private static boolean registered;
    private static boolean fileLoaded;
    @Nullable
    private static FileTime seenModified;
    private static volatile List<String> problems = List.of();
    private static int ticks;
    /** Mobs whose finalizeSpawn began outside Forge's redirected calls, not yet done (weak: a mob never added is forgotten). */
    private static final Set<Mob> PENDING = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final AtomicLong DONE = new AtomicLong(), CHANGED = new AtomicLong(), NANOS = new AtomicLong();

    private MobEquipment() {}

    public static boolean enabled() {
        return Patches.isOn(PATCH);
    }

    public static MobEquipmentRules rules() {
        return current;
    }

    public static List<String> problems() {
        return problems;
    }

    public static Path path() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE);
    }

    /** Mobs looked at since the server started, and slots changed (tests, {@code /mobequipment list}). */
    public static long done() {
        return DONE.get();
    }

    public static long changed() {
        return CHANGED.get();
    }

    /** Nanoseconds spent applying the rules since the server started (tests, {@code /mobequipment list}). */
    public static long nanos() {
        return NANOS.get();
    }

    /** Called once from Camafy's mod constructor; registers nothing while the patch is off. */
    public static synchronized void init(IEventBus forge) {
        if (registered || !enabled()) return;
        registered = true;
        CamafyCommands.add("mobequipment", "what mobs spawn with: list, reload, test <entity> (rules in config/" + FILE + ")");
        forge.addListener((ServerAboutToStartEvent e) -> {
            synchronized (MobEquipment.class) {
                if (!fileLoaded) loadFile();
            }
        });
        forge.addListener((ServerStoppedEvent e) -> {
            synchronized (MobEquipment.class) {
                fileLoaded = false;
                seenModified = null;
            }
            put(MobEquipmentRules.EMPTY);
            PENDING.clear();
        });
        forge.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END && ++ticks % 20 == 0) watchFile();
        });
        forge.addListener((TickEvent.LevelTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END && !e.level.isClientSide() && !PENDING.isEmpty()) drain(e.level);
        });
        forge.addListener((TagsUpdatedEvent e) -> current.clearCache());
        MobEquipmentCommand.init(forge);
    }

    private static void put(MobEquipmentRules rules) {
        current = rules;
        active = !rules.isEmpty();
    }

    // ------------------------------------------------------------------ the hooks

    /** The head of {@code Mob.finalizeSpawn}: the mob is noted, to be done once its equipment is in. */
    public static void finalizing(Mob mob) {
        if (active) PENDING.add(mob);
    }

    /** The head of {@code ServerLevel.addFreshEntity} and {@code WorldGenRegion.addFreshEntity}: a noted mob is done now. */
    public static void adding(Entity entity, ServerLevel level) {
        if (!active || PENDING.isEmpty() || !(entity instanceof Mob mob)) return;
        if (PENDING.remove(mob)) apply(mob, level);
    }

    private static void drain(Level level) {
        List<Mob> due = new ArrayList<>();
        synchronized (PENDING) {
            for (Mob m : PENDING) if (m.level() == level && m.isAddedToWorld()) due.add(m);
            PENDING.removeAll(due);
        }
        for (Mob m : due) if (m.isAlive()) apply(m, level);
    }

    /** Applies the rules to each of the mob's slots, once. */
    static void apply(Mob mob, @Nullable Level level) {
        MobEquipmentRules rules = current;
        if (rules.isEmpty()) return;
        long t0 = System.nanoTime();
        DONE.incrementAndGet();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack stack = mob.getItemBySlot(slot);
            if (stack.isEmpty()) continue;
            MobEquipmentRules.Rule rule = rules.decide(stack.getItem(), mob.getType(), slot, level);
            if (rule == null) continue;
            if (rule.chance < 1 && ThreadLocalRandom.current().nextDouble() >= rule.chance) continue;
            mob.setItemSlot(slot, rule.replace == null ? ItemStack.EMPTY : replacement(stack, rule.replace));
            CHANGED.incrementAndGet();
        }
        NANOS.addAndGet(System.nanoTime() - t0);
    }

    /** The new item with the old one's count, NBT (enchantments, a name, trims) and wear in proportion. */
    static ItemStack replacement(ItemStack old, net.minecraft.world.item.Item item) {
        ItemStack out = new ItemStack(item, Math.max(1, Math.min(old.getCount(), item.getMaxStackSize(new ItemStack(item)))));
        CompoundTag tag = old.getTag();
        if (tag != null) out.setTag(tag.copy());
        if (out.isDamageableItem()) {
            int oldMax = old.getMaxDamage();
            int damage = oldMax > 0 ? (int) Math.round((double) old.getDamageValue() / oldMax * out.getMaxDamage()) : 0;
            out.setDamageValue(Math.max(0, Math.min(out.getMaxDamage() - 1, damage)));
        } else if (out.hasTag()) {
            Objects.requireNonNull(out.getTag()).remove("Damage");
        }
        return out;
    }

    // ------------------------------------------------------------------ the file

    /** Reads the file: a missing one is no rules, a broken one keeps what is in force. */
    public static synchronized boolean loadFile() {
        Path file = path();
        fileLoaded = true;
        seenModified = lastModified(file);
        if (!Files.exists(file)) {
            problems = List.of();
            put(MobEquipmentRules.EMPTY);
            return true;
        }
        try {
            List<String> found = new ArrayList<>();
            MobEquipmentRules read = MobEquipmentRules.fromJsonText(Files.readString(file, StandardCharsets.UTF_8), found);
            problems = List.copyOf(found);
            for (String p : found) Camafy.LOGGER.warn("[Camafy] mob equipment: {}: {}", FILE, p);
            put(read);
            Camafy.LOGGER.info("[Camafy] mob equipment: {} from {}", read, FILE);
            return true;
        } catch (IOException | RuntimeException e) {
            problems = List.of(FILE + " can't be read (" + e + "); the rules in force are kept");
            Camafy.LOGGER.warn("[Camafy] mob equipment: {} can't be read, the rules in force are kept: {}", FILE, e.toString());
            return false;
        }
    }

    private static void watchFile() {
        FileTime now = lastModified(path());
        synchronized (MobEquipment.class) {
            if (!fileLoaded || Objects.equals(now, seenModified)) return;
        }
        if (loadFile()) Camafy.LOGGER.info("[Camafy] mob equipment: the file changed on disk, {} in force", current);
    }

    @Nullable
    private static FileTime lastModified(Path file) {
        try {
            return Files.exists(file) ? Files.getLastModifiedTime(file) : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** For tests: whether a server is running with the rules in force. */
    static boolean active(@Nullable MinecraftServer server) {
        return server != null && active;
    }
}
