package net.camacraft.camafy.client.vs.instancing;

import dev.engine_room.flywheel.api.instance.Instancer;
import dev.engine_room.flywheel.api.model.Model;
import dev.engine_room.flywheel.api.task.Plan;
import dev.engine_room.flywheel.api.visual.DynamicVisual;
import dev.engine_room.flywheel.api.visual.Effect;
import dev.engine_room.flywheel.api.visual.EffectVisual;
import dev.engine_room.flywheel.api.visual.ShaderLightVisual;
import dev.engine_room.flywheel.api.visualization.VisualizationContext;
import dev.engine_room.flywheel.api.visualization.VisualizationManager;
import dev.engine_room.flywheel.lib.instance.InstanceTypes;
import dev.engine_room.flywheel.lib.instance.TransformedInstance;
import dev.engine_room.flywheel.lib.task.RunnablePlan;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.LevelAccessor;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;

/**
 * The Flywheel half of {@link InstancedShips}: one {@link Effect} per level whose visual holds an instance per ship of
 * every instanced family, each from the instancer of its family's model, so a family is one instanced draw per material
 * however many ships it has. With {@link ShipModels}, the only class of the module that names Flywheel's classes; both
 * are loaded only when Flywheel is.
 */
final class FlywheelShips implements InstancedShips.Renderer {

    private @Nullable Families effect;
    private @Nullable VisualizationManager attachedTo;
    private static volatile @Nullable FamiliesVisual visual;
    private static volatile LongSet sections = new LongOpenHashSet();

    FlywheelShips() {
        // touch the API now, so a Flywheel that lacks it shows at construction (where it is caught)
        if (InstanceTypes.TRANSFORMED == null) throw new IllegalStateException("no transformed instance type");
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

    private static final class Drawn {
        final TransformedInstance instance;
        final int family;

        Drawn(TransformedInstance instance, int family) {
            this.instance = instance;
            this.family = family;
        }
    }

    /** Draws the families: an instance per ship, moved every frame to the ship's interpolated pose. */
    private static final class FamiliesVisual implements EffectVisual<Families>, DynamicVisual, ShaderLightVisual {
        private final VisualizationContext ctx;
        private final ClientLevel level;
        private final Long2ObjectOpenHashMap<Drawn> drawn = new Long2ObjectOpenHashMap<>();
        private final LongOpenHashSet seen = new LongOpenHashSet();
        private @Nullable SectionCollector collector;
        private boolean deleted;

        FamiliesVisual(VisualizationContext ctx, ClientLevel level) {
            this.ctx = ctx;
            this.level = level;
        }

        @Override
        public Plan<DynamicVisual.Context> planFrame() {
            return RunnablePlan.of(this::frame);
        }

        private synchronized void frame() {
            if (deleted || InstancedShips.failed()) return;
            try {
                InstancedShips.frame();
                InstancedShips.View view = InstancedShips.view();
                if (view.level() != level) {
                    clear();
                    return;
                }
                Vec3i origin = ctx.renderOrigin();
                long now = InstancedShips.ticks();
                int delay = InstancedShips.showDelayTicks();
                seen.clear();
                for (InstancedShips.FamilyView family : view.families()) {
                    Instancer<TransformedInstance> instancer = null;
                    long[] ships = family.ships();
                    int[] mins = family.mins();
                    long[] joined = family.joinedTicks();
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
                            d.instance.delete();
                            drawn.remove(id);
                            d = null;
                        }
                        if (d == null) {
                            if (instancer == null) {
                                instancer = ctx.instancerProvider().instancer(InstanceTypes.TRANSFORMED, (Model) family.model());
                            }
                            d = new Drawn(instancer.createInstance(), family.id());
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
                        d.instance.pose.set(pose);
                        d.instance.setChanged();
                        seen.add(id);
                    }
                }
                if (drawn.size() != seen.size()) {
                    var it = drawn.long2ObjectEntrySet().fastIterator();
                    while (it.hasNext()) {
                        Long2ObjectMap.Entry<Drawn> e = it.next();
                        if (seen.contains(e.getLongKey())) continue;
                        e.getValue().instance.delete();
                        InstancedShips.hidden(e.getLongKey(), false);
                        it.remove();
                    }
                }
            } catch (Throwable t) {
                clear();
                InstancedShips.fail(t);
            }
        }

        private void clear() {
            for (Drawn d : drawn.values()) d.instance.delete();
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
