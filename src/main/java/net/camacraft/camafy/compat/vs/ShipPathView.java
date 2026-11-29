package net.camacraft.camafy.compat.vs;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@code /shippath view}: a path drawn for one staff member as particles sent to that player alone (no channel, nothing
 * placed in the world). A node is a column of end-rod sparks (the first one green flames, the last one red flames,
 * the node the ship is heading for a wider ring); a leg is a line of dust that goes from blue at its start to red at its
 * end, so its direction reads; the closing leg of a loop or a restart (last node back to the first) is orange.
 * Redrawn every 5 ticks for the seconds asked; one view per player.
 *
 * <p>Since 0.1.137.
 */
final class ShipPathView {
    private static final Map<UUID, View> VIEWS = new ConcurrentHashMap<>();
    /** Dust points a redraw may send at most, so a long path stays cheap. */
    static final int MAX_POINTS = 400;
    static final int PERIOD = 5;

    private record View(String path, long until) {}

    private ShipPathView() {}

    static void show(ServerPlayer player, String path, int seconds) {
        VIEWS.put(player.getUUID(), new View(path, player.serverLevel().getGameTime() + seconds * 20L));
    }

    static boolean hide(ServerPlayer player) {
        return VIEWS.remove(player.getUUID()) != null;
    }

    /** Server thread, once per level tick. */
    static void tick(ServerLevel level) {
        if (VIEWS.isEmpty() || level.getGameTime() % PERIOD != 0) return;
        for (Iterator<Map.Entry<UUID, View>> it = VIEWS.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, View> e = it.next();
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(e.getKey());
            View v = e.getValue();
            ShipPaths.Path path = ShipPaths.get(v.path());
            if (player == null || path == null || level.getGameTime() > v.until()) {
                it.remove();
                continue;
            }
            if (player.serverLevel() != level || !path.dimension.equals(level.dimension())) continue;
            draw(player, path);
        }
    }

    private static void draw(ServerPlayer player, ShipPaths.Path path) {
        List<ShipPaths.Node> nodes = path.nodes;
        int n = nodes.size();
        if (n == 0) return;
        // dust per block, thinned when the whole path would pass the budget
        double total = 0;
        int legs = legCount(path);
        for (int i = 0; i < legs; i++) total += nodes.get(i).pos().distanceTo(nodes.get((i + 1) % n).pos());
        double step = Math.max(1.0, total / MAX_POINTS);
        for (int i = 0; i < legs; i++) {
            Vec3 a = nodes.get(i).pos(), b = nodes.get((i + 1) % n).pos();
            boolean closing = i == n - 1;
            double len = a.distanceTo(b);
            int points = (int) Math.max(1, Math.floor(len / step));
            for (int k = 0; k <= points; k++) {
                double f = points == 0 ? 0 : (double) k / points;
                Vec3 at = a.lerp(b, f);
                Vector3f colour = closing ? new Vector3f(1.0F, 0.55F, 0.0F) : new Vector3f((float) f, 0.25F, (float) (1.0 - f));
                send(player, new DustParticleOptions(colour, 0.8F), at);
            }
        }
        for (int i = 0; i < n; i++) {
            Vec3 p = nodes.get(i).pos();
            ParticleOptions marker = i == 0 ? ParticleTypes.HAPPY_VILLAGER : i == n - 1 ? ParticleTypes.FLAME : ParticleTypes.END_ROD;
            for (int h = 0; h < 5; h++) send(player, marker, p.add(0, h * 0.4, 0));
            if (path.running && i == path.index) {
                for (int a = 0; a < 8; a++) {
                    double ang = a * Math.PI / 4.0;
                    send(player, ParticleTypes.END_ROD, p.add(Math.cos(ang) * 0.8, 0.2, Math.sin(ang) * 0.8));
                }
            }
        }
    }

    /** The legs between the nodes, and the closing one where the path goes round (loop, restart: back to the first). */
    static int legCount(ShipPaths.Path path) {
        int n = path.nodes.size();
        if (n < 2) return 0;
        return path.mode == ShipPaths.Mode.LOOP || path.mode == ShipPaths.Mode.RESTART ? n : n - 1;
    }

    private static void send(ServerPlayer player, ParticleOptions particle, Vec3 at) {
        player.connection.send(new ClientboundLevelParticlesPacket(particle, true, at.x, at.y, at.z, 0.0F, 0.0F, 0.0F, 0.0F, 1));
    }
}
