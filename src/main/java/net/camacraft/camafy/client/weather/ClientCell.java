package net.camacraft.camafy.client.weather;

import net.camacraft.camafy.weather.Weathers;
import net.camacraft.camafy.weather.impl.CellBase;
import net.camacraft.camafy.weather.impl.CellState;
import org.jetbrains.annotations.Nullable;

/** A cell as the client knows it: last synced state, moved and faded locally in step with the server. */
final class ClientCell extends CellBase {
    int revision;
    @Nullable WeatherRenderer renderer;
    boolean hidesVanilla;

    ClientCell(CellState s) {
        super(s.id(), s.type(), Weathers.type(s.type()).orElse(null), s.profile());
        apply(s, true);
    }

    void apply(CellState s, boolean fresh) {
        revision = s.revision();
        profile = s.profile();
        vx = s.vx();
        vz = s.vz();
        // Continue smoothly along the drift instead of jumping when a correction is small.
        double dx = s.x() - x, dz = s.z() - z;
        boolean jump = fresh || dx * dx + dz * dz > 4.0;
        x = s.x();
        z = s.z();
        prevX = jump ? x : x - vx;
        prevZ = jump ? z : z - vz;
        // The same for the radius of a cell growing or shrinking: a small correction slides in over the tick.
        double dr = s.radius() - radius;
        radiusRate = s.radiusRate();
        radius = s.radius();
        prevRadius = fresh || Math.abs(dr) > 4.0 ? radius : radius - radiusRate;
        falloff = s.falloff();
        strength = s.strength();
        strengthTarget = s.strengthTarget();
        strengthRate = s.strengthRate();
        fade = s.fade();
        if (fresh) prevFade = fade;
        ending = s.ending();
        age = s.age();
        seed = s.seed();
        data = s.data() == null ? new net.minecraft.nbt.CompoundTag() : s.data();
        refreshRenderer();
    }

    void refreshRenderer() {
        renderer = ClientWeathers.renderer(typeId);
        hidesVanilla = renderer != null && renderer.replacesVanillaPrecipitation();
    }
}
