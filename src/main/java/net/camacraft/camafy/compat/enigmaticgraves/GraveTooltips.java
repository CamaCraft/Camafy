package net.camacraft.camafy.compat.enigmaticgraves;

import net.camacraft.camafy.patch.Patches;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * What Jade says about an Enigmatic Graves grave (0.1.143, patch {@code grave_tooltips}; Jade's side in
 * {@link GraveJadePlugin}). The mod's own Jade line is "RIP: name"; a player looking at a grave learns nothing more:
 * whether it is theirs, how old it is, how to get the items back, or whether anyone else can. Under it, for the owner:
 * "Your grave", its age, and "Right-click it, or sneak onto it, to take your items back" (without the sneaking when the
 * mod's {@code sneakRetrieval} is off); for anyone else: "&lt;name&gt;'s grave", its age, "Only &lt;name&gt; can take
 * these items back", and in CamaCraft Frontiers' Warzone with the {@code warzone_graves} patch on, when it can be robbed
 * ({@link GraveRobbing}) or that it was. The age, the robbing state and the mod's setting come from the server with
 * Jade's data for the entity ({@code CamafyGrave}: {@code Made}, {@code Sneak}, {@code RobIn} in milliseconds, 0 now,
 * -1 never; {@code RobbedBy}); without them (a server without Camafy's patch) only who owns it and how to open it.
 */
public final class GraveTooltips {
    public static final String PATCH = "grave_tooltips";
    static final String KEY = "CamafyGrave";

    private GraveTooltips() {}

    public static boolean on() {
        return Patches.isOn(PATCH) && GraveAccess.ready();
    }

    /** The server's half: what the client can't know, put into Jade's data for the grave looked at. */
    public static void serverData(CompoundTag data, @Nullable Entity grave) {
        if (!on() || grave == null || !GraveAccess.isGrave(grave)) return;
        CompoundTag out = new CompoundTag();
        out.putLong("Made", Graves.madeAt(grave));
        out.putBoolean("Sneak", sneakRetrieval());
        CompoundTag mark = Graves.mark(grave);
        if (mark.hasUUID("RobbedBy")) out.putString("RobbedBy", mark.getString("RobbedByName"));
        long robIn = -1L;
        if (!mark.hasUUID("RobbedBy") && GraveConfig.warzoneRobbing() && grave.level() instanceof ServerLevel level
                && GraveRobbing.inWarzone(level, grave.position())) {
            long waited = System.currentTimeMillis() - Graves.madeAt(grave);
            robIn = Math.max(0L, GraveConfig.robbableAfterMillis() - waited);
        }
        out.putLong("RobIn", robIn);
        data.put(KEY, out);
    }

    /** The client's half: the lines under the mod's own, for this player looking at this grave. */
    public static List<Component> lines(Entity grave, Player viewer, CompoundTag serverData) {
        List<Component> out = new ArrayList<>();
        if (!on() || !GraveAccess.isGrave(grave)) return out;
        UUID owner = GraveAccess.owner(grave);
        String name = GraveAccess.ownerName(grave);
        CompoundTag d = serverData.getCompound(KEY);
        boolean known = serverData.contains(KEY);
        boolean mine = owner != null && viewer != null && owner.equals(viewer.getUUID());
        if (mine) {
            out.add(Component.translatableWithFallback("camafy.grave.yours", "Your grave").withStyle(ChatFormatting.GREEN));
        } else {
            out.add(Component.translatableWithFallback("camafy.grave.theirs", "%s's grave", name).withStyle(ChatFormatting.YELLOW));
        }
        long made = d.getLong("Made");
        if (known && made > 0L) {
            out.add(Component.translatableWithFallback("camafy.grave.made", "Made %s ago",
                    age(System.currentTimeMillis() - made)).withStyle(ChatFormatting.GRAY));
        }
        boolean sneak = !known || d.getBoolean("Sneak");
        if (mine) {
            out.add(sneak
                    ? Component.translatableWithFallback("camafy.grave.take_sneak", "Right-click it, or sneak onto it, to take your items back")
                    : Component.translatableWithFallback("camafy.grave.take", "Right-click it to take your items back"));
            String robber = d.getString("RobbedBy");
            if (!robber.isEmpty()) {
                out.add(Component.translatableWithFallback("camafy.grave.robbed_yours", "%s took part of its materials", robber)
                        .withStyle(ChatFormatting.RED));
            }
            return out;
        }
        out.add(Component.translatableWithFallback("camafy.grave.only_owner", "Only %s can take these items back", name)
                .withStyle(ChatFormatting.GRAY));
        if (!d.getString("RobbedBy").isEmpty()) {
            out.add(Component.translatableWithFallback("camafy.grave.robbed", "It has been robbed already").withStyle(ChatFormatting.GRAY));
        } else if (known && d.contains("RobIn") && d.getLong("RobIn") == 0L) {
            out.add(Component.translatableWithFallback("camafy.grave.robbable", "Warzone: right-click it to take part of its materials")
                    .withStyle(ChatFormatting.RED));
        } else if (known && d.getLong("RobIn") > 0L) {
            out.add(Component.translatableWithFallback("camafy.grave.robbable_in", "Warzone: it can be robbed in %s",
                    age(d.getLong("RobIn"))).withStyle(ChatFormatting.GOLD));
        }
        return out;
    }

    /** Whether Enigmatic Graves hands a grave back to its owner sneaking onto it ({@code sneakRetrieval}; true when unread). */
    static boolean sneakRetrieval() {
        try {
            Class<?> configs = Class.forName("dev.quarris.enigmaticgraves.config.GraveConfigs");
            Object common = configs.getField("COMMON").get(null);
            Object value = common.getClass().getField("sneakRetrieval").get(common);
            Object on = value.getClass().getMethod("get").invoke(value);
            return !(on instanceof Boolean b) || b;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return true;
        }
    }

    /** A span of real time in words: "3 minutes", "2 hours 5 minutes", "4 days". */
    static String age(long millis) {
        long minutes = Math.max(1L, millis / 60_000L);
        if (minutes < 60) return minutes + (minutes == 1 ? " minute" : " minutes");
        long hours = minutes / 60;
        if (hours < 48) {
            long rest = minutes % 60;
            return hours + (hours == 1 ? " hour" : " hours") + (rest == 0 ? "" : " " + rest + (rest == 1 ? " minute" : " minutes"));
        }
        long days = hours / 24;
        return days + " days";
    }
}
