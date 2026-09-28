package net.camacraft.camafy.client.weather;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.camacraft.camafy.weather.WeatherCell;
import net.camacraft.camafy.weather.impl.CellIndex;
import net.camacraft.camafy.weather.impl.CellState;
import net.camacraft.camafy.weather.impl.CellSyncPacket;
import net.camacraft.camafy.weather.impl.WeatherSource;
import net.minecraft.client.multiplayer.ClientLevel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The cells one client level knows. Render thread only (except {@link #candidates}). */
final class ClientWeatherState implements WeatherSource {
    final ClientLevel level;
    final List<ClientCell> cells = new ArrayList<>();
    private final List<ClientCell> cellsView = Collections.unmodifiableList(cells);
    private final Long2ObjectOpenHashMap<ClientCell> byId = new Long2ObjectOpenHashMap<>();
    private final CellIndex index = new CellIndex();
    private volatile int count;
    boolean frozen;

    ClientWeatherState(ClientLevel level) {
        this.level = level;
    }

    @Override public boolean isEmpty() { return count == 0; }
    @Override public WeatherCell[] candidates(double x, double z) { return index.candidates(x, z); }
    @Override public List<ClientCell> cells() { return cellsView; }
    @Override public boolean frozen() { return frozen; }

    void apply(CellSyncPacket packet) {
        if (packet.reset()) {
            cells.clear();
            byId.clear();
        }
        frozen = packet.frozen();
        for (CellState s : packet.upserts()) {
            ClientCell c = byId.get(s.id());
            if (c == null) {
                c = new ClientCell(s);
                byId.put(c.id, c);
                cells.add(c);
            } else {
                c.apply(s, false);
            }
        }
        for (long id : packet.removals()) {
            ClientCell c = byId.remove(id);
            if (c != null) cells.remove(c);
        }
        count = cells.size();
        index.rebuild(cells);
    }

    void tick() {
        if (cells.isEmpty()) return;
        boolean reindex = false;
        for (ClientCell c : cells) {
            c.step(frozen);
            if (c.spanChanged()) reindex = true;
        }
        if (reindex) index.rebuild(cells);
    }

    void refreshRenderers() {
        for (ClientCell c : cells) c.refreshRenderer();
    }
}
