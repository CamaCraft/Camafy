package net.camacraft.camafy.schedule;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

import java.time.DateTimeException;
import java.time.ZoneId;

/**
 * {@code [schedules]} in camafy-common.toml (0.1.108): the time zone every schedule of the pack is read in (shops'
 * opening times, scheduled announcements), so "Saturday 18:00" means the same to every mod on the server.
 */
public final class ScheduleConfig {
    private static ForgeConfigSpec.ConfigValue<String> ZONE;
    private static volatile String warned = "";

    private ScheduleConfig() {}

    /** Called once while {@code CamafyConfig} builds its spec. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Schedules (shops' opening times, scheduled announcements).").push("schedules");
        ZONE = b.comment("The time zone schedules are read in: an id such as Europe/London, America/Chicago or UTC. Empty: the time",
                        "zone of the machine the server runs on.")
                .define("timeZone", "");
        b.pop();
    }

    /** The zone schedules are read in: the configured one, else the machine's. */
    public static ZoneId zone() {
        String id = ZONE == null ? "" : ConfigUtil.getOr(ZONE, "").trim();
        if (id.isEmpty()) return ZoneId.systemDefault();
        try {
            return ZoneId.of(id);
        } catch (DateTimeException e) {
            if (!id.equals(warned)) {
                warned = id;
                Camafy.LOGGER.warn("Camafy: [schedules] timeZone '{}' is no time zone; the machine's ({}) is used", id, ZoneId.systemDefault());
            }
            return ZoneId.systemDefault();
        }
    }
}
