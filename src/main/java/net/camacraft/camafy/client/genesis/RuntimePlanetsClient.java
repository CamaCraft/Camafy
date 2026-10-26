package net.camacraft.camafy.client.genesis;

import com.google.gson.JsonParser;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.genesis.GenesisRuntimePlanets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The client half of {@link GenesisRuntimePlanets}: a planet made while the server runs, added to this client's copy of
 * Genesis' body registry (from {@code camafy:genesis}), and on an integrated server the insert into the registries the
 * host's client shares with its server, made on the client thread so the sky isn't being drawn from it meanwhile.
 * Since 0.1.46.
 */
public final class RuntimePlanetsClient {
    private static final ResourceKey<Registry<Object>> CELESTIALS = ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath("genesis", "celestials"));

    private RuntimePlanetsClient() {}

    public static void init() {
        GenesisRuntimePlanets.setClientSide(new GenesisRuntimePlanets.ClientSide() {
            @Override
            public void received(ResourceLocation id, String json) {
                RuntimePlanetsClient.received(id, json);
            }

            @Override
            public boolean insertWhileServerWaits(Registry<Object> registry, ResourceLocation id, Object celestial) {
                return RuntimePlanetsClient.insertWhileServerWaits(registry, id, celestial);
            }

            @Override
            public void removed(ResourceLocation id) {
                RuntimePlanetsClient.removed(id);
            }

            @Override
            public boolean removeWhileServerWaits(Registry<Object> registry, ResourceLocation id) {
                Minecraft mc = Minecraft.getInstance();
                if (mc.isSameThread()) return net.camacraft.camafy.world.WorldRemovals.removeEntry(registry, id);
                CompletableFuture<Boolean> task = mc.submit(() -> net.camacraft.camafy.world.WorldRemovals.removeEntry(registry, id));
                try {
                    return task.get(1, TimeUnit.SECONDS);
                } catch (TimeoutException | ExecutionException e) {
                    task.cancel(false);
                    return false;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    task.cancel(false);
                    return false;
                }
            }
        });
    }

    /** A body the server took out: out of this client's registry (the host's shares the server's, already done). */
    public static void removed(ResourceLocation id) {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        if (connection == null) return;
        Registry<Object> registry = connection.registryAccess().registry(CELESTIALS).orElse(null);
        if (registry != null && registry.containsKey(id) && net.camacraft.camafy.world.WorldRemovals.removeEntry(registry, id)) {
            Camafy.LOGGER.info("[Camafy] Genesis body {} taken out of this client's sky", id);
        }
    }

    /** A body from the server: into this client's registry unless it has it (the host's shares the server's). */
    public static void received(ResourceLocation id, String json) {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        if (connection == null) return;
        Registry<Object> registry = connection.registryAccess().registry(CELESTIALS).orElse(null);
        if (registry == null || registry.containsKey(id)) return;
        Object celestial = GenesisRuntimePlanets.decode(JsonParser.parseString(json), connection.registryAccess());
        if (celestial != null && GenesisRuntimePlanets.insert(registry, id, celestial)) {
            Camafy.LOGGER.info("[Camafy] Genesis planet {} added to this client's sky", id);
        }
    }

    /**
     * Called on the integrated server's thread: inserts on the client thread and waits for it, at most a second. False when
     * it didn't happen in time (the server thread then inserts itself; the queued task is cancelled).
     */
    public static boolean insertWhileServerWaits(Registry<Object> registry, ResourceLocation id, Object celestial) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSameThread()) return GenesisRuntimePlanets.insert(registry, id, celestial);
        CompletableFuture<Boolean> task = mc.submit(() -> GenesisRuntimePlanets.insert(registry, id, celestial));
        try {
            return task.get(1, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            task.cancel(false);
            return task.isDone() && !task.isCancelled() && task.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            task.cancel(false);
            return false;
        } catch (ExecutionException e) {
            return false;
        }
    }
}
