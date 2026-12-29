package net.camacraft.camafy.client.vs.instancing;

import dev.engine_room.flywheel.api.instance.InstanceType;
import dev.engine_room.flywheel.api.instance.Instancer;
import dev.engine_room.flywheel.api.model.Model;
import dev.engine_room.flywheel.api.task.Plan;
import dev.engine_room.flywheel.api.visual.DynamicVisual;
import dev.engine_room.flywheel.api.visual.Effect;
import dev.engine_room.flywheel.api.visual.EffectVisual;
import dev.engine_room.flywheel.api.visual.ShaderLightVisual;
import dev.engine_room.flywheel.api.visualization.VisualizationContext;
import dev.engine_room.flywheel.api.visualization.VisualizationManager;
import dev.engine_room.flywheel.lib.task.RunnablePlan;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.camacraft.camafy.client.render.FlywheelDrawStages;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.FrustumIntersection;
import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.io.BufferedReader;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The Flywheel half of {@link InstancedShips}: one {@link Effect} per level whose visual holds an instance per ship of
 * every instanced family, each from the instancer of its family's model, so a family is one instanced draw per material
 * however many ships it has. Only the translucent models of several ships in view are drawn ship by ship, from the
 * farthest to the nearest. With {@link ShipModels} and {@link ShipInstance}, the only classes of the module that name
 * Flywheel's classes; they are loaded only when Flywheel is.
 *
 * <p>The instances are lit by {@code camafy:light/shipyard.glsl}, which uses pieces of Flywheel's own
 * {@code internal/light_lut.glsl}: each time a visual is made (a level, a resource reload) the file in effect is checked
 * for them ({@link #LIGHT_LUT_PIECES}), and the module stands down for the session if one is missing, rather than hand
 * Flywheel a shader that doesn't compile (a failed compile switches Flywheel off for everything it draws).
 */
final class FlywheelShips implements InstancedShips.Renderer {

    private @Nullable Families effect;
    private @Nullable VisualizationManager attachedTo;
    private static volatile @Nullable FamiliesVisual visual;
    private static volatile LongSet sections = new LongOpenHashSet();

    /** What {@code camafy:light/shipyard.glsl} calls and reads in Flywheel's {@code internal/light_lut.glsl} (1.0.6's). */
    private static final String[] LIGHT_LUT_PIECES = {
            "bool _flw_chunkCoordToSectionIndex(ivec3 sectionPos, out uint index)",
            "uvec2 _flw_lightAt(uint sectionOffset, uvec3 blockInSectionPos)",
            "uint _flw_fetchSolid3x3x3(uint sectionOffset, ivec3 blockInSectionPos)",
            "uint[27] _flw_fetchLight3x3x3(uint sectionOffset, ivec3 blockInSectionPos, uint solidMask)",
            "vec3 _flw_lightForDirection(uint[27] lights, vec3 interpolant, uint c00, uint c01, uint c10, uint c11, uint oppositeMask)",
            "_FLW_LIGHT_SECTION_SIZE_INTS", "_FLW_COMPLETELY_SOLID", "_flw_index3x3x3(x, y, z)", "_flw_validCountToAo(validCount)",
            "_FLW_EPSILON", "_FLW_LIGHT_NORMALIZER", "_FLW_LIGHT_SMOOTHNESS"
    };

    FlywheelShips() {
        // touch the API now, so a Flywheel that lacks it shows at construction (where it is caught)
        if (ShipInstance.PLAIN == null) throw new IllegalStateException("no ship instance type");
    }

    /** A Flywheel shader source ({@code namespace:path}) as the resource packs in effect give it, or null. */
    private static @Nullable String shaderSource(String namespace, String path) {
        try {
            Optional<Resource> resource = Minecraft.getInstance().getResourceManager().getResource(new ResourceLocation(namespace, "flywheel/" + path));
            if (resource.isEmpty()) return null;
            try (BufferedReader reader = resource.get().openAsReader()) {
                return reader.lines().collect(Collectors.joining("\n"));
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** Whether the Flywheel shaders in effect are Colorful Lighting's: its vertex stage has a colored light to write. */
    private static boolean colorful() {
        String vertexApi = shaderSource("flywheel", "internal/api_impl.vert");
        return vertexApi != null && vertexApi.contains("v_lightColor");
    }

    /** Whether Colorful Lighting's colored light has the shape the ship shaders write (its struct's three fields). */
    private static boolean colorfulWritable() {
        String vertexApi = shaderSource("flywheel", "internal/api_impl.vert");
        String types = shaderSource("colorful_lighting", "colored_light_types.glsl");
        return vertexApi != null && vertexApi.contains("ColoredLightFloatData data;") && types != null
                && types.contains("vec3 lightColor;") && types.contains("float skyLight;") && types.contains("float alpha;");
    }

    /** Whether Colorful Lighting's sampler is the one {@code camafy:instance/ship_colorful.vert} calls. */
    private static boolean colorfulReadable() {
        String colored = shaderSource("colorful_lighting", "colored_light.glsl");
        return colored != null && colored.contains("ColoredLightFloatData sampleLightColor(ivec3 blockPos, ivec2 instanceLight)");
    }

    /** Why the ship shaders can't be used with the Flywheel shaders in effect, or null when they can. */
    private static @Nullable String shadersUnusable() {
        String lut = shaderSource("flywheel", "internal/light_lut.glsl");
        if (lut == null) return "Flywheel's internal/light_lut.glsl wasn't found";
        for (String piece : LIGHT_LUT_PIECES) {
            if (!lut.contains(piece)) return "Flywheel's internal/light_lut.glsl has no '" + piece + "'";
        }
        if (colorful() && !colorfulWritable()) {
            return "Colorful Lighting's Flywheel shaders aren't the ones the ship shaders were written for";
        }
        return null;
    }

    /**
     * The instance type for the Flywheel shaders in effect: plain Flywheel's; Colorful Lighting's with its colored light
     * read in the shipyard; or Colorful Lighting's with white light, when its sampler isn't the known one or with
     * {@code -Dcamafy.instancedShipsColoredLight=false}.
     */
    private static InstanceType<ShipInstance> instanceType() {
        if (!colorful()) return ShipInstance.PLAIN;
        boolean colored = !"false".equalsIgnoreCase(System.getProperty("camafy.instancedShipsColoredLight")) && colorfulReadable();
        return colored ? ShipInstance.COLORFUL : ShipInstance.COLORFUL_WHITE;
    }

    @Override
    public void attach(ClientLevel level, boolean wanted) {
        VisualizationManager manager = VisualizationManager.get(level);
        if (manager == null || !wanted) {
            if (manager != null && manager == attachedTo && effect != null) manager.effects().queueRemove(effect);
            attachedTo = null;
            effect = null;
            return;
        }
        if (manager != attachedTo || effect == null || effect.level != level) {
            if (attachedTo == manager && effect != null) manager.effects().queueRemove(effect);
            effect = new Families(level);
            manager.effects().queueAdd(effect);
            attachedTo = manager;
        }
    }

    @Override
    public boolean live(ClientLevel level) {
        return VisualizationManager.get(level) != null;
    }

    @Override
    public Object bake(ShipContent content, ClientLevel level, int refX, int refY, int refZ) {
        return ShipModels.bake(content, level, refX, refY, refZ);
    }

    @Override
    public String describe(Object model) {
        return model instanceof ShipModels.Baked baked ? ShipModels.describe(baked) : String.valueOf(model);
    }

    @Override
    public void lightSections(LongSet set) {
        sections = set;
        FamiliesVisual v = visual;
        if (v != null) v.sections(set);
    }

    /** The effect the visual hangs on: nothing but the level. */
    private static final class Families implements Effect {
        final ClientLevel level;

        Families(ClientLevel level) {
            this.level = level;
        }

        @Override
        public LevelAccessor level() {
            return level;
        }

        @Override
        public EffectVisual<?> visualize(VisualizationContext ctx, float partialTick) {
            FamiliesVisual v = new FamiliesVisual(ctx, level);
            visual = v;
            return v;
        }
    }

    /** A ship's instances: of its family's solid model and of its translucent one (either may be null). */
    private static final class Drawn {
        final @Nullable ShipInstance opaque;
        final @Nullable ShipInstance translucent;
        final @Nullable Model translucentModel;
        final int family;
        /** The bias of the instancer the translucent instance is in. */
        int bias = TRANSLUCENT_BIAS;
        /** How far the ship's box is from the camera this frame, squared (a translucent ship in view). */
        double distance;

        Drawn(@Nullable ShipInstance opaque, @Nullable ShipInstance translucent, @Nullable Model translucentModel, int family) {
            this.opaque = opaque;
            this.translucent = translucent;
            this.translucentModel = translucentModel;
            this.family = family;
        }

        void delete() {
            if (opaque != null) opaque.delete();
            if (translucent != null) translucent.delete();
        }

        void place(Matrix4d pose, int grass, int foliage, int water) {
            if (opaque != null) place(opaque, pose, grass, foliage, water);
            if (translucent != null) place(translucent, pose, grass, foliage, water);
        }

        private static void place(ShipInstance instance, Matrix4d pose, int grass, int foliage, int water) {
            instance.pose.set(pose);
            instance.grass = grass;
            instance.foliage = foliage;
            instance.water = water;
            instance.setChanged();
        }
    }

    /** The bias of a family's translucent model's instancer: drawn after every family's solid model (bias 0). */
    private static final int TRANSLUCENT_BIAS = 1;

    /** So many of the nearest translucent ships in view are sorted at most: each is a draw of its own. */
    private static final int MAX_SORTED = 128;

    private static final Comparator<Drawn> FARTHEST_FIRST = (a, b) -> Double.compare(b.distance, a.distance);

    /** Draws the families: an instance per ship, moved every frame to the ship's interpolated pose. */
    private static final class FamiliesVisual implements EffectVisual<Families>, DynamicVisual, ShaderLightVisual {
        private final VisualizationContext ctx;
        private final ClientLevel level;
        private final Long2ObjectOpenHashMap<Drawn> drawn = new Long2ObjectOpenHashMap<>();
        private final LongOpenHashSet seen = new LongOpenHashSet();
        /** The translucent ships in view this frame. */
        private final List<Drawn> seeThrough = new ArrayList<>();
        private final int[] places = new int[MAX_SORTED];
        /** The camera, relative to Flywheel's origin. */
        private final Vector3d eye = new Vector3d();
        private final Matrix4d toShip = new Matrix4d();
        private final Vector3d point = new Vector3d();
        private @Nullable SectionCollector collector;
        private boolean deleted;
        private final InstanceType<ShipInstance> type;
        /** The see-through models' type: one of their own where Flywheel has a pass after the translucent terrain to draw it in. */
        private final InstanceType<ShipInstance> seeThroughType;

        FamiliesVisual(VisualizationContext ctx, ClientLevel level) {
            this.ctx = ctx;
            this.level = level;
            String unusable = shadersUnusable();
            if (unusable != null) InstancedShips.standDown(unusable);
            this.type = instanceType();
            // with one pass a ship's parts share a type: Flywheel draws the parts of one type in their order (the bias), but the
            // types in none, and glass drawn before the solid parts hides them
            boolean secondPass = ModPresence.isLoaded("createpropulsion") && Patches.isOn("propulsion_draws_once")
                    && !"false".equals(System.getProperty("camafy.propulsionDrawsOnce")) && FlywheelDrawStages.splits();
            this.seeThroughType = secondPass ? ShipInstance.seeThrough(type) : type;
            if (secondPass) FlywheelDrawStages.drawLate(seeThroughType);
        }

        @Override
        public Plan<DynamicVisual.Context> planFrame() {
            return RunnablePlan.of(this::frame);
        }

        private synchronized void frame(DynamicVisual.Context frame) {
            if (deleted || InstancedShips.failed()) return;
            try {
                InstancedShips.frame();
                InstancedShips.View view = InstancedShips.view();
                if (view.level() != level) {
                    clear();
                    return;
                }
                Vec3i origin = ctx.renderOrigin();
                Vec3 camera = frame.camera().getPosition();
                eye.set(camera.x - origin.getX(), camera.y - origin.getY(), camera.z - origin.getZ());
                long now = InstancedShips.ticks();
                int delay = InstancedShips.showDelayTicks();
                seen.clear();
                seeThrough.clear();
                for (InstancedShips.FamilyView family : view.families()) {
                    ShipModels.Baked baked = (ShipModels.Baked) family.model();
                    Instancer<ShipInstance> opaque = null, translucent = null;
                    long[] ships = family.ships();
                    int[] mins = family.mins();
                    long[] joined = family.joinedTicks();
                    int[] tints = family.tints();
                    for (int i = 0; i < ships.length; i++) {
                        long id = ships[i];
                        if (now < joined[i] + delay) continue;
                        Matrix4d pose = ShipRef.of(level, id).shipToWorld(ShipRef.Pose.RENDER);
                        if (pose == null) {
                            InstancedShips.noPose(id);
                            continue;
                        }
                        Drawn d = drawn.get(id);
                        if (d != null && d.family != family.id()) {
                            d.delete();
                            drawn.remove(id);
                            d = null;
                        }
                        if (d == null) {
                            if (opaque == null && baked.opaque() != null) {
                                opaque = ctx.instancerProvider().instancer(type, baked.opaque());
                            }
                            if (translucent == null && baked.translucent() != null) {
                                translucent = ctx.instancerProvider().instancer(seeThroughType, baked.translucent(), TRANSLUCENT_BIAS);
                            }
                            d = new Drawn(opaque == null ? null : opaque.createInstance(), translucent == null ? null : translucent.createInstance(),
                                    baked.translucent(), family.id());
                            // where the ship's box starts in the shipyard: its light is read there
                            for (ShipInstance instance : new ShipInstance[]{d.opaque, d.translucent}) {
                                if (instance == null) continue;
                                instance.cornerX = mins[i * 3];
                                instance.cornerY = mins[i * 3 + 1];
                                instance.cornerZ = mins[i * 3 + 2];
                            }
                            drawn.put(id, d);
                        }
                        // every frame, not only when the instance is made: a visual Flywheel replaced (its render origin
                        // moved) clears the hidden ships when it is deleted, which may be after this one's first frame
                        InstancedShips.hidden(id, true);
                        // ship-to-world, then the model's corner in the shipyard, then Flywheel's origin: all in doubles
                        pose.translate(mins[i * 3], mins[i * 3 + 1], mins[i * 3 + 2]);
                        pose.m30(pose.m30() - origin.getX());
                        pose.m31(pose.m31() - origin.getY());
                        pose.m32(pose.m32() - origin.getZ());
                        d.place(pose, tints[i * 3], tints[i * 3 + 1], tints[i * 3 + 2]);
                        if (d.translucent != null) {
                            if (inView(pose, family, frame.frustum())) {
                                d.distance = distanceSqr(pose, family);
                                seeThrough.add(d);
                            } else {
                                drawAt(d, TRANSLUCENT_BIAS);
                            }
                        }
                        seen.add(id);
                    }
                }
                sortSeeThrough();
                if (drawn.size() != seen.size()) {
                    var it = drawn.long2ObjectEntrySet().fastIterator();
                    while (it.hasNext()) {
                        Long2ObjectMap.Entry<Drawn> e = it.next();
                        if (seen.contains(e.getLongKey())) continue;
                        e.getValue().delete();
                        InstancedShips.hidden(e.getLongKey(), false);
                        it.remove();
                    }
                }
            } catch (Throwable t) {
                clear();
                InstancedShips.fail(t);
            }
        }

        /**
         * Draws the translucent models of the ships in view from the farthest to the nearest: they write depth, so one drawn
         * before what is behind it hides that. Flywheel keeps no order within an instancer, but it draws instancers by their
         * bias: each of these ships goes to an instancer of its own, a nearer ship's with a higher bias. A single one in view,
         * the ones past {@link #MAX_SORTED} (the farthest) and the ones out of view are in the one they share, drawn first.
         */
        private void sortSeeThrough() {
            int n = seeThrough.size();
            int sorted = n < 2 ? 0 : Math.min(n, MAX_SORTED);
            if (sorted > 0) seeThrough.sort(FARTHEST_FIRST);
            int first = n - sorted;
            for (int i = 0; i < first; i++) drawAt(seeThrough.get(i), TRANSLUCENT_BIAS);
            for (int i = 0; i < sorted; i++) places[i] = seeThrough.get(first + i).bias;
            DrawOrder.arrange(places, sorted, TRANSLUCENT_BIAS);
            for (int i = 0; i < sorted; i++) drawAt(seeThrough.get(first + i), places[i]);
        }

        /** Moves a ship's translucent instance to its model's instancer of this bias (Flywheel drops one left empty). */
        private void drawAt(Drawn d, int bias) {
            if (d.bias == bias) return;
            ctx.instancerProvider().instancer(seeThroughType, d.translucentModel, bias).stealInstance(d.translucent);
            d.bias = bias;
        }

        /** Whether the sphere round a ship's box is in the camera's view. {@code pose}: the box's lowest corner to Flywheel's origin. */
        private boolean inView(Matrix4d pose, InstancedShips.FamilyView box, FrustumIntersection frustum) {
            pose.transformPosition(point.set(box.sizeX() * 0.5, box.sizeY() * 0.5, box.sizeZ() * 0.5));
            double x = point.x, y = point.y, z = point.z;
            double radius = pose.transformDirection(point.set(box.sizeX() * 0.5, box.sizeY() * 0.5, box.sizeZ() * 0.5)).length();
            return frustum.testSphere((float) x, (float) y, (float) z, (float) radius);
        }

        /** How far the camera is from a ship's box, squared; 0 inside it. */
        private double distanceSqr(Matrix4d pose, InstancedShips.FamilyView box) {
            pose.invertAffine(toShip).transformPosition(point.set(eye));
            point.sub(Math.max(0.0, Math.min(box.sizeX(), point.x)), Math.max(0.0, Math.min(box.sizeY(), point.y)),
                    Math.max(0.0, Math.min(box.sizeZ(), point.z)));
            return pose.transformDirection(point).lengthSquared();
        }

        private void clear() {
            for (Drawn d : drawn.values()) d.delete();
            drawn.clear();
            // a newer visual may be drawing already (Flywheel made it before deleting this one): its ships stay hidden
            FamiliesVisual current = visual;
            if (current == null || current == this) InstancedShips.nothingDrawn();
        }

        void sections(LongSet set) {
            SectionCollector c = collector;
            if (c != null) c.sections(set);
        }

        @Override
        public void setSectionCollector(SectionCollector collector) {
            this.collector = collector;
            collector.sections(sections);
        }

        @Override
        public void update(float partialTick) {
        }

        @Override
        public synchronized void delete() {
            deleted = true;
            clear();
            if (visual == this) visual = null;
        }
    }
}
