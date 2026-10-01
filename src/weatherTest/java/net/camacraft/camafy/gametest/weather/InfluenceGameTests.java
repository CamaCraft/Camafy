package net.camacraft.camafy.gametest.weather;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.weather.Influences;
import net.camacraft.camafy.weather.impl.LevelInfluences;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.Locale;

/**
 * DEV ONLY (src/weatherTest): the atmospheric influences ({@link Influences}) on a real server.
 * Run with {@code gradlew runGameTestServer -PweatherTests}.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class InfluenceGameTests {
    private static final String FLOOR = "weather_floor";
    private static final ResourceLocation A = Camafy.id("test_a"), B = Camafy.id("test_b");

    private static void check(GameTestHelper helper, boolean ok, String what) {
        if (!ok) helper.fail(what);
    }

    private static void near(GameTestHelper helper, double actual, double expected, double tolerance, String what) {
        if (Math.abs(actual - expected) > tolerance) {
            helper.fail(String.format(Locale.ROOT, "%s: expected %.4f, got %.4f", what, expected, actual));
        }
    }

    /** Publish, sum, replace, retract, the edge falloff, and the wire and disk formats round-trip. */
    @GameTest(template = FLOOR, batch = "camafy_influences")
    public static void publishQueryRetractAndSave(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Influences.clear(level);
        try {
            Vec3 at = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
            BlockPos here = helper.absolutePos(new BlockPos(1, 2, 1));
            check(helper, Influences.sources(level).isEmpty() && !Influences.any(level, Influences.DUST), "nothing to begin with");
            Influences.Source s = Influences.publish(level, A, Influences.DUST, at.x, at.z, 100.0, 1.0F, 200);
            near(helper, s.factorAt(at.x, at.z), 1.0, 1e-6, "full at the centre");
            near(helper, s.factorAt(at.x + 70.0, at.z), 1.0, 1e-6, "full to the inner 70% of the radius");
            near(helper, s.factorAt(at.x + 85.0, at.z), 0.5, 1e-6, "half way through the edge");
            near(helper, s.factorAt(at.x + 100.0, at.z), 0.0, 1e-6, "nothing at the radius");
            near(helper, Influences.at(level, Influences.DUST, here), 1.0, 1e-6, "read back");
            Influences.publish(level, B, Influences.DUST, at.x, at.z, 100.0, 0.5F, -1);
            near(helper, Influences.at(level, Influences.DUST, here), 1.5, 1e-6, "two owners add up");
            Influences.publish(level, A, Influences.DUST, at.x, at.z, 100.0, 0.25F, 200);
            near(helper, Influences.at(level, Influences.DUST, here), 0.75, 1e-6, "the same owner and kind replaces");
            near(helper, Influences.peak(level, Influences.DUST), 0.5, 1e-6, "peak is the strongest single source");
            Influences.publishEverywhere(level, A, Influences.HEAT, 0.3F, 200);
            near(helper, Influences.at(level, Influences.HEAT, at.x + 100000.0, at.z), 0.3, 1e-6, "a placeless source is everywhere");
            check(helper, Influences.retractAll(level, A) == 2, "retractAll counts the owner's sources");
            check(helper, Influences.sources(level).size() == 1 && Influences.sources(level).get(0).owner().equals(B), "B's is left");
            long now = level.getGameTime();
            Influences.Source timed = new Influences.Source(A, Influences.COOLING, false, 0, 0, 10, 2.0F, now, 100);
            near(helper, timed.strengthAt(now + 50), 1.0, 1e-6, "linear fade: half strength half way");
            check(helper, timed.expired(now + 100) && !timed.expired(now + 99), "expired at the end of its lifetime");
            check(helper, timed.remaining(now + 30) == 70, "remaining");
            // disk and wire
            CompoundTag tag = LevelInfluences.of(level).save(new CompoundTag());
            Influences.Source loaded = Influences.Source.load(tag.getList("sources", 10).getCompound(0));
            check(helper, loaded.equals(Influences.sources(level).get(0)), "saved and loaded alike");
            var buf = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
            loaded.write(buf);
            check(helper, Influences.Source.read(buf).equals(loaded), "written and read alike");
        } finally {
            Influences.clear(level);
        }
        helper.succeed();
    }

    /** A source that has faded is forgotten by the level's tick. */
    @GameTest(template = FLOOR, batch = "camafy_influences_tick", timeoutTicks = 100)
    public static void fadedSourcesAreForgotten(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Influences.clear(level);
        Vec3 at = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        Influences.publish(level, A, Influences.DUST, at.x, at.z, 50.0, 1.0F, 20);
        Influences.publish(level, B, Influences.DUST, at.x, at.z, 50.0, 1.0F, -1);
        helper.runAfterDelay(40, () -> {
            try {
                check(helper, Influences.sources(level).size() == 1, "the timed source is gone, the holding one stays: " + Influences.sources(level));
                check(helper, Influences.sources(level).get(0).owner().equals(B), "B holds");
            } finally {
                Influences.clear(level);
            }
            helper.succeed();
        });
    }
}
