package net.camacraft.camafy.region;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The staff's selection tool for regions (0.1.134): an item a mod hands out ({@link #give}); a left click on a block
 * sets the first corner, a right click the second, and the box between them is the holder's {@link #selection}, which
 * the mod's command then takes (a safe area, a jail, a game's region). While the tool is held the box is outlined with
 * particles sent to its holder alone; {@link #show} outlines any region for one player for a while (a command's
 * {@code info}). Nothing here does anything until a mod gives the tool: the item is an ordinary one marked in its NBT
 * ({@value #TAG}), a click with it changes nothing in the world, and a selection is only two corners kept in memory.
 * Server thread.
 */
public final class RegionSelections {
    /** The mark in the tool's NBT. */
    public static final String TAG = "camafy_region_tool";
    private static final int OUTLINE_EVERY = 10;
    /** Dust points an outline sends a player at most each time it is drawn (every 10 ticks): about 120, shared by its edges or rings. */
    private static final int MAX_POINTS = 120;
    private static final DustParticleOptions SELECTION = new DustParticleOptions(new Vector3f(1.0F, 0.85F, 0.2F), 1.0F);
    private static final DustParticleOptions SHOWN = new DustParticleOptions(new Vector3f(0.3F, 0.9F, 1.0F), 1.0F);

    /** Two corners in one world; either may be missing while the staff member is still clicking. */
    public record Selection(String dimension, @Nullable BlockPos first, @Nullable BlockPos second) {
        public boolean complete() {
            return first != null && second != null;
        }

        /** The box holding both corner blocks, or null while a corner is missing. */
        @Nullable
        public Region.Box box() {
            return complete() ? Region.Box.of(first, second) : null;
        }

        /** The selection as an area named {@code name}, or null while a corner is missing. */
        @Nullable
        public Area area(String name, int priority) {
            Region.Box b = box();
            return b == null ? null : new Area(name, dimension, b, priority);
        }
    }

    private record Shown(String dimension, Region region, long until) {}

    private static final Map<UUID, Selection> SELECTIONS = new ConcurrentHashMap<>();
    private static final Map<UUID, Shown> SHOWING = new ConcurrentHashMap<>();
    private static boolean started;

    private RegionSelections() {}

    public static synchronized void init(IEventBus forge) {
        if (started) return;
        started = true;
        forge.addListener(EventPriority.HIGH, false, PlayerInteractEvent.LeftClickBlock.class, RegionSelections::onLeftClick);
        forge.addListener(EventPriority.HIGH, false, PlayerInteractEvent.RightClickBlock.class, RegionSelections::onRightClick);
        forge.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END) tick(e.getServer());
        });
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            SELECTIONS.remove(e.getEntity().getUUID());
            SHOWING.remove(e.getEntity().getUUID());
        });
        forge.addListener((ServerStoppedEvent e) -> {
            SELECTIONS.clear();
            SHOWING.clear();
        });
    }

    // ------------------------------------------------------------------ the tool

    /** A new selection tool. */
    public static ItemStack tool() {
        ItemStack stack = new ItemStack(Items.GOLDEN_HOE);
        CompoundTag tag = stack.getOrCreateTag();
        tag.putBoolean(TAG, true);
        tag.putBoolean("Unbreakable", true);
        tag.putInt("HideFlags", 6);
        stack.setHoverName(Component.literal("Region tool").withStyle(s -> s.withColor(ChatFormatting.GOLD).withItalic(false)));
        CompoundTag display = stack.getOrCreateTagElement("display");
        ListTag lore = new ListTag();
        lore.add(StringTag.valueOf(Component.Serializer.toJson(Component.literal("Left click a block: first corner").withStyle(s -> s.withColor(ChatFormatting.GRAY).withItalic(false)))));
        lore.add(StringTag.valueOf(Component.Serializer.toJson(Component.literal("Right click a block: second corner").withStyle(s -> s.withColor(ChatFormatting.GRAY).withItalic(false)))));
        display.put("Lore", lore);
        return stack;
    }

    public static boolean isTool(ItemStack stack) {
        return !stack.isEmpty() && stack.hasTag() && stack.getTag().getBoolean(TAG);
    }

    /** Puts a tool into the player's inventory (dropped at their feet when it is full). */
    public static void give(ServerPlayer player) {
        ItemStack stack = tool();
        if (!player.getInventory().add(stack)) player.drop(stack, false);
    }

    /** The player's selection: both corners, one, or none (never null). */
    public static Selection selection(ServerPlayer player) {
        Selection s = SELECTIONS.get(player.getUUID());
        return s == null ? new Selection(player.level().dimension().location().toString(), null, null) : s;
    }

    /** Sets a corner as a click with the tool does (a corner in another world starts the selection anew). */
    public static Selection setCorner(ServerPlayer player, boolean first, BlockPos pos) {
        String dim = player.level().dimension().location().toString();
        Selection now = SELECTIONS.compute(player.getUUID(), (id, had) -> {
            BlockPos a = had != null && had.dimension.equals(dim) ? had.first : null;
            BlockPos b = had != null && had.dimension.equals(dim) ? had.second : null;
            return first ? new Selection(dim, pos.immutable(), b) : new Selection(dim, a, pos.immutable());
        });
        return now;
    }

    public static void clear(ServerPlayer player) {
        SELECTIONS.remove(player.getUUID());
    }

    /** Outlines {@code region} of the world {@code dimension} for {@code player} alone, for {@code ticks}. */
    public static void show(ServerPlayer player, String dimension, Region region, int ticks) {
        MinecraftServer server = player.server;
        SHOWING.put(player.getUUID(), new Shown(dimension, region, server.getTickCount() + Math.max(1, ticks)));
        if (dimension.equals(player.level().dimension().location().toString())) outline(player, region, SHOWN);
    }

    // ------------------------------------------------------------------ clicks

    private static void onLeftClick(PlayerInteractEvent.LeftClickBlock e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !isTool(e.getItemStack())) return;
        e.setCanceled(true);
        if (e.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        told(p, setCorner(p, true, e.getPos()), "First");
    }

    private static void onRightClick(PlayerInteractEvent.RightClickBlock e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !isTool(e.getItemStack())) return;
        e.setCanceled(true);
        if (e.getHand() != InteractionHand.MAIN_HAND) return;
        told(p, setCorner(p, false, e.getPos()), "Second");
    }

    private static void told(ServerPlayer p, Selection s, String which) {
        BlockPos at = "First".equals(which) ? s.first : s.second;
        String text = which + " corner " + at.getX() + ", " + at.getY() + ", " + at.getZ();
        Region.Box box = s.box();
        if (box != null) {
            text += String.format(java.util.Locale.ROOT, " (%.0f by %.0f by %.0f blocks)", box.maxX() - box.minX(), box.maxY() - box.minY(), box.maxZ() - box.minZ());
            outline(p, box, SELECTION);
        }
        p.displayClientMessage(Component.literal(text).withStyle(ChatFormatting.GOLD), true);
    }

    // ------------------------------------------------------------------ the outline

    private static void tick(MinecraftServer server) {
        if (SELECTIONS.isEmpty() && SHOWING.isEmpty()) return;
        int now = server.getTickCount();
        if (now % OUTLINE_EVERY != 0) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            String dim = p.level().dimension().location().toString();
            Selection s = SELECTIONS.get(p.getUUID());
            if (s != null && s.dimension.equals(dim) && (isTool(p.getMainHandItem()) || isTool(p.getOffhandItem()))) {
                Region.Box box = s.box();
                if (box != null) outline(p, box, SELECTION);
                else if (s.first != null) outline(p, Region.Box.of(s.first, s.first), SELECTION);
                else if (s.second != null) outline(p, Region.Box.of(s.second, s.second), SELECTION);
            }
            Shown shown = SHOWING.get(p.getUUID());
            if (shown != null) {
                if (shown.until <= now) SHOWING.remove(p.getUUID());
                else if (shown.dimension.equals(dim)) outline(p, shown.region, SHOWN);
            }
        }
    }

    /** Draws the region's edges near the player with dust only they are sent. */
    private static void outline(ServerPlayer p, Region region, DustParticleOptions dust) {
        if (!(p.level() instanceof ServerLevel level)) return;
        if (region instanceof Region.Box b) {
            box(level, p, b.bounds(), dust);
        } else if (region instanceof Region.Cylinder c) {
            double lo = Math.max(c.minY(), p.getY() - 24), hi = Math.min(c.maxY(), p.getY() + 24);
            ring(level, p, c.x(), p.getY() + 0.1, c.z(), c.radius(), dust, MAX_POINTS / 3);
            if (Double.isFinite(c.minY()) && lo == c.minY()) ring(level, p, c.x(), lo, c.z(), c.radius(), dust, MAX_POINTS / 3);
            if (Double.isFinite(c.maxY()) && hi == c.maxY()) ring(level, p, c.x(), hi, c.z(), c.radius(), dust, MAX_POINTS / 3);
        } else if (region instanceof Region.Sphere s) {
            double dy = p.getY() + 0.1 - s.y();
            double r2 = s.radius() * s.radius() - dy * dy;
            if (r2 > 0) ring(level, p, s.x(), p.getY() + 0.1, s.z(), Math.sqrt(r2), dust, MAX_POINTS / 2);
            ring(level, p, s.x(), s.y(), s.z(), s.radius(), dust, MAX_POINTS / 2);
        }
    }

    private static void box(ServerLevel level, ServerPlayer p, AABB b, DustParticleOptions dust) {
        double perimeter = 4 * ((b.maxX - b.minX) + (b.maxY - b.minY) + (b.maxZ - b.minZ));
        double step = Math.max(0.5, perimeter / (MAX_POINTS - 12)); // each of the 12 edges adds its end point
        double[] xs = {b.minX, b.maxX}, ys = {b.minY, b.maxY}, zs = {b.minZ, b.maxZ};
        for (double y : ys) for (double z : zs) line(level, p, new Vec3(b.minX, y, z), new Vec3(b.maxX, y, z), step, dust);
        for (double x : xs) for (double z : zs) line(level, p, new Vec3(x, b.minY, z), new Vec3(x, b.maxY, z), step, dust);
        for (double x : xs) for (double y : ys) line(level, p, new Vec3(x, y, b.minZ), new Vec3(x, y, b.maxZ), step, dust);
    }

    private static void line(ServerLevel level, ServerPlayer p, Vec3 a, Vec3 b, double step, DustParticleOptions dust) {
        double len = a.distanceTo(b);
        int n = Math.max(1, (int) Math.ceil(len / step));
        for (int i = 0; i <= n; i++) {
            Vec3 q = a.lerp(b, i / (double) n);
            if (q.distanceToSqr(p.position()) > 64 * 64) continue;
            level.sendParticles(p, dust, true, q.x, q.y, q.z, 1, 0, 0, 0, 0);
        }
    }

    private static void ring(ServerLevel level, ServerPlayer p, double cx, double y, double cz, double r, DustParticleOptions dust, int maxPoints) {
        int n = (int) Math.max(16, Math.min(maxPoints, 2 * Math.PI * r / 0.75));
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            double x = cx + Math.cos(a) * r, z = cz + Math.sin(a) * r;
            double dx = x - p.getX(), dz = z - p.getZ();
            if (dx * dx + dz * dz > 64 * 64) continue;
            level.sendParticles(p, dust, true, x, y, z, 1, 0, 0, 0, 0);
        }
    }

    /** For tests: the selection kept for a player id. */
    @Nullable
    public static Selection peek(UUID player) {
        return SELECTIONS.get(player);
    }

    static MinecraftServer server() {
        return ServerLifecycleHooks.getCurrentServer();
    }
}
