package net.camacraft.camafy.weather.impl;

import net.camacraft.camafy.data.SavedDataUtil;
import net.camacraft.camafy.weather.Influences;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * One dimension's atmospheric influences on the server: saved with the level
 * ({@code data/camafy_influences.dat}), pruned at the end of each level tick, and sent whole to
 * every player in the dimension whenever they change (they are few and small), and to a player
 * who has just arrived. Server thread only.
 */
public final class LevelInfluences extends SavedData {
    public static final String DATA_NAME = "camafy_influences";

    private final List<Influences.Source> sources = new ArrayList<>();
    private final List<Influences.Source> view = Collections.unmodifiableList(sources);
    private final Set<UUID> arrivals = new HashSet<>();
    private boolean changed;

    private LevelInfluences() {}

    public static LevelInfluences of(ServerLevel level) {
        return SavedDataUtil.get(level, DATA_NAME, LevelInfluences::load, LevelInfluences::new);
    }

    /** The live sources (unmodifiable, the server's own list). */
    public List<Influences.Source> sources() {
        return view;
    }

    /** Adds a source, replacing the owner's earlier one of the same kind. */
    public void put(Influences.Source source) {
        remove(source.owner(), source.kind());
        sources.add(source);
        changed = true;
        setDirty();
    }

    public boolean remove(ResourceLocation owner, ResourceLocation kind) {
        boolean removed = false;
        for (Iterator<Influences.Source> it = sources.iterator(); it.hasNext(); ) {
            Influences.Source s = it.next();
            if (s.owner().equals(owner) && s.kind().equals(kind)) {
                it.remove();
                removed = true;
            }
        }
        if (removed) {
            changed = true;
            setDirty();
        }
        return removed;
    }

    public int removeAll(ResourceLocation owner) {
        int n = 0;
        for (Iterator<Influences.Source> it = sources.iterator(); it.hasNext(); ) {
            if (it.next().owner().equals(owner)) {
                it.remove();
                n++;
            }
        }
        if (n > 0) {
            changed = true;
            setDirty();
        }
        return n;
    }

    public int clear() {
        int n = sources.size();
        if (n > 0) {
            sources.clear();
            changed = true;
            setDirty();
        }
        return n;
    }

    /** A player who needs everything (login, respawn, dimension change): sent on the next tick of their level. */
    public void noteArrival(ServerPlayer player) {
        arrivals.add(player.getUUID());
    }

    /** End of the level's tick: forget what has faded away, tell the players what changed. */
    public void tick(ServerLevel level) {
        long now = level.getGameTime();
        for (Iterator<Influences.Source> it = sources.iterator(); it.hasNext(); ) {
            if (it.next().expired(now)) {
                it.remove();
                changed = true;
                setDirty();
            }
        }
        if (!changed && arrivals.isEmpty()) return;
        List<ServerPlayer> players = level.players();
        if (!players.isEmpty()) {
            InfluenceSyncPacket packet = new InfluenceSyncPacket(level.dimension().location(), new ArrayList<>(sources));
            for (ServerPlayer player : players) {
                if (!changed && !arrivals.contains(player.getUUID())) continue;
                if (WeatherNetwork.CHANNEL.hasChannel(player)) WeatherNetwork.CHANNEL.toPlayer(player, packet);
            }
        }
        // An arrival not in this level yet (still switching dimension) is served by the level they land in.
        arrivals.clear();
        changed = false;
    }

    // ---- persistence ----------------------------------------------------------------------------

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Influences.Source s : sources) list.add(s.save());
        tag.put("sources", list);
        return tag;
    }

    static LevelInfluences load(CompoundTag tag) {
        LevelInfluences li = new LevelInfluences();
        ListTag list = tag.getList("sources", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            try {
                li.sources.add(Influences.Source.load(list.getCompound(i)));
            } catch (RuntimeException ignored) {
                // a malformed entry (an id that no longer parses) is dropped rather than losing the level's data
            }
        }
        // Clients know nothing yet: the first tick sends the lot.
        li.changed = !li.sources.isEmpty();
        return li;
    }
}
