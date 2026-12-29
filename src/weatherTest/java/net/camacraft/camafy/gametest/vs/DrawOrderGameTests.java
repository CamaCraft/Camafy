package net.camacraft.camafy.gametest.vs;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.vs.instancing.DrawOrder;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * The places see-through ships are drawn at ({@link DrawOrder}): they rise from the farthest ship to the nearest, and a ship
 * keeps its place while the order allows it. And the order of the faces of one ship.
 */
@GameTestHolder(Camafy.MODID)
@PrefixGameTestTemplate(false)
public class DrawOrderGameTests {
    private static final int FLOOR = 1;

    /** Arranges a copy of {@code places}; notes a place that doesn't rise and more than {@code most} changed ones. */
    private static int[] arranged(List<String> problems, String what, int[] places, int most) {
        int[] out = places.clone();
        DrawOrder.arrange(out, out.length, FLOOR);
        int last = FLOOR, changed = 0;
        for (int i = 0; i < out.length; i++) {
            if (out[i] <= last) problems.add(what + ": place " + i + " doesn't rise in " + Arrays.toString(out));
            last = out[i];
            if (out[i] != places[i]) changed++;
        }
        if (changed > most) problems.add(what + ": " + changed + " places changed, " + Arrays.toString(places) + " to " + Arrays.toString(out));
        return out;
    }

    /** {@code places} with one that has none yet put in at {@code at}. */
    private static int[] with(int[] places, int at) {
        int[] out = new int[places.length + 1];
        System.arraycopy(places, 0, out, 0, at);
        out[at] = FLOOR;
        System.arraycopy(places, at, out, at + 1, places.length - at);
        return out;
    }

    private static void swap(int[] places, int i) {
        int p = places[i];
        places[i] = places[i + 1];
        places[i + 1] = p;
    }

    @GameTest(template = "weather_floor", batch = "camafy_draw_order")
    public static void nearerShipsAreDrawnLaterAndKeepTheirPlaces(GameTestHelper helper) {
        List<String> problems = new ArrayList<>();
        int[] places = arranged(problems, "new", new int[]{FLOOR, FLOOR, FLOOR, FLOOR}, 4);
        places = arranged(problems, "nothing moved", places, 0);
        swap(places, 1);
        places = arranged(problems, "two passed each other", places, 1);
        places = arranged(problems, "one came in between", with(places, 2), 1);
        places = arranged(problems, "one came in as the farthest", with(places, 0), 1);
        places = arranged(problems, "one came in as the nearest", with(places, places.length), 1);
        places = arranged(problems, "one left", Arrays.copyOfRange(places, 1, places.length), 0);
        // one after the other into the same gap, until it is used up and after that
        for (int i = 0; i < 40; i++) places = arranged(problems, "into the same gap", with(places, 1), places.length + 1);
        // a hundred ships passing each other at random
        Random random = new Random(1L);
        places = arranged(problems, "a hundred", new int[100], 100);
        for (int i = 0; i < 2000; i++) {
            swap(places, random.nextInt(places.length - 1));
            places = arranged(problems, "a hundred, passing", places, 100);
        }
        // the numbers used up: they start again from the bottom
        places = arranged(problems, "used up", new int[]{5, (1 << 30) + 5}, 2);
        if (places[1] > 1 << 20) problems.add("used up: still at " + places[1]);
        if (problems.isEmpty()) helper.succeed();
        else helper.fail(problems.size() + ": " + String.join("; ", problems.subList(0, Math.min(3, problems.size()))));
    }

    /**
     * A box of 3x3x3 glass blocks round something in its middle: the 54 faces outside and the six that look at the middle,
     * listed block by block from one side. The six come first, whichever side the box is seen from, or the near wall hides them.
     */
    @GameTest(template = "weather_floor", batch = "camafy_draw_order")
    public static void theInnerFacesOfAGlassBoxAreDrawnFirst(GameTestHelper helper) {
        List<float[]> faces = new ArrayList<>();
        List<Boolean> inner = new ArrayList<>();
        for (int slice = 0; slice < 3; slice++) {
            for (int axis = 0; axis < 3; axis++) {
                for (int side = 0; side < 2; side++) {
                    for (int cell = 0; cell < 9; cell++) {
                        float[] at = new float[3];
                        at[axis] = side * 3;
                        at[(axis + 1) % 3] = cell % 3 + 0.5F;
                        at[(axis + 2) % 3] = cell / 3 + 0.5F;
                        if ((int) Math.min(2, at[2]) != slice) continue;
                        faces.add(at);
                        inner.add(false);
                    }
                    float[] at = {1.5F, 1.5F, 1.5F};
                    at[axis] = 1 + side;
                    if ((int) at[2] != slice) continue;
                    faces.add(at);
                    inner.add(true);
                }
            }
        }
        float[] centres = new float[faces.size() * 3];
        for (int i = 0; i < faces.size(); i++) System.arraycopy(faces.get(i), 0, centres, i * 3, 3);
        int[] order = DrawOrder.fromTheMiddle(centres);
        helper.assertTrue(faces.size() == 60 && order.length == 60, faces.size() + " faces, " + order.length + " in the order");
        helper.assertTrue(Arrays.stream(order).distinct().count() == 60, "a face is drawn twice: " + Arrays.toString(order));
        for (int i = 0; i < 60; i++) helper.assertTrue(inner.get(order[i]) == i < 6, "place " + i + " is wrong: " + Arrays.toString(order));
        helper.assertTrue(DrawOrder.fromTheMiddle(new float[0]).length == 0, "no faces, but an order");
        helper.succeed();
    }
}
