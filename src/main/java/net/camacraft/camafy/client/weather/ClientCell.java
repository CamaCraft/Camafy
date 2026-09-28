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
        radius = s.radius();
        falloff = s.falloff();
        strength = s.strength();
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
