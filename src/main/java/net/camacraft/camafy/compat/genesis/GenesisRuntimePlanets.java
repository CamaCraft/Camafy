package net.camacraft.camafy.compat.genesis;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.compat.fantasy.FantasyWorlds;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.camacraft.camafy.world.Dimensions;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Worlds made while the server runs as VS Genesis planets ({@code genesis.runtimeWorldPlanets}; empty by default since
 * 0.1.50, when the owner wanted a planet only by command: {@code /planet create}, {@code moon} or {@code add}).
 *
 * <p><b>Why:</b> Genesis keeps its bodies in a datapack registry ({@code genesis:celestials}) whose ids are dimension ids
 * ({@code minecraft:overworld} is Earth, {@code genesis:moon} the moon), reads it fresh wherever it needs a body, and
 * syncs it to clients at login. A world of Multiworld's has no body: Genesis drew vanilla's sun and moon over it (the
 * owner, 2026-10-23: "When I went to another overworld, it showed the normal vanilla sun and moon"), a ship flying up out
 * of it never reached space, and space had no planet to land on for it.
 *
 * <p><b>How:</b> each world a world mod made ({@link FantasyWorlds#madeByWorldMod}: one of Fantasy's, or one in
 * Multiworld's world list, which vanilla opens as an ordinary level from the next start) that the setting names and
 * Genesis has no body for gets one, as Fantasy makes it or when the server has started (since 0.1.47 also a world made
 * before Camafy did this, which has no file yet): for an overworld-kind world Earth's body (size, gravity, breathable atmosphere and Earth's colours), any other
 * kind a smaller one with a thinner atmosphere, on an orbit of its own round Genesis' sun {@code genesis.runtimePlanetSpacing}
 * (24,000; 6,000 before 0.1.50) blocks beyond the outermost planet round the sun (Earth is at 15,000), its year longer by
 * Kepler's law. A world made by {@code /planet create} or {@code /planet moon} gets the body that command asked for
 * instead ({@link #expect}). It is
 * <ul>
 *   <li>written to a datapack in the world folder ({@code datapacks/camafy_runtime_planets/data/<namespace>/genesis/
 *   celestials/<path>.json}), which Genesis loads from the next start on (vanilla enables a new world datapack by itself;
 *   an admin may edit the file, or disable the pack to keep the worlds plain);</li>
 *   <li>added to the running registry (Forge's {@code MappedRegistry.unfreeze}, register, freeze), on the server and on
 *   every client with Camafy ({@code camafy:genesis}, a clientbound body as JSON); a player who logs in later gets it
 *   with the rest of the registry. On an integrated server the host's client shares the server's registries, so the
 *   insert runs on the client thread while the server thread waits (at most a second): neither is reading it then.</li>
 * </ul>
 * Deleting the world deletes its file; the body stays in the running registry until the server stops (Genesis skips a
 * landing on a world that doesn't exist). A world deleted and made again in one session gets its file back. A world
 * Genesis or another datapack already has a body for is left alone. {@code -Dcamafy.genesisRuntimePlanets=false} forces
 * it off for a run, and {@code -Dcamafy.genesisRuntimePlanetsLive=false} keeps the running registry as it is (the
 * planet from the next start). Since 0.1.46.
 */
public final class GenesisRuntimePlanets {
    public static final String PACK = "camafy_runtime_planets";
    // 2 since 0.1.50: Camafy's body settings (Settings) go over it too; 3: a body taken out (Removed)
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("genesis"), "3");
    static final ResourceKey<Registry<Object>> CELESTIALS = ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath("genesis", "celestials"));
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.genesisRuntimePlanets"));
    /** {@code -Dcamafy.genesisRuntimePlanetsLive=false}: the datapack file only, the planet from the next start. */
    private static final boolean LIVE = !"false".equalsIgnoreCase(System.getProperty("camafy.genesisRuntimePlanetsLive"));
    private static final double EARTH_ORBIT = 15000;
    private static final double EARTH_YEAR = 4600000;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    /** The bodies this session added to the running registry, by world: written again if a world is deleted and made again. */
    private static final Map<ResourceLocation, JsonObject> ADDED = new ConcurrentHashMap<>();
    /** Bodies a command asked for, by the world about to be made for them ({@link #expect}). */
    private static final Map<ResourceLocation, JsonObject> PENDING = new ConcurrentHashMap<>();

    private static volatile ClientSide clientSide;

    private GenesisRuntimePlanets() {}

    /** What the client half ({@code client.genesis.RuntimePlanetsClient}) does; set by it on clients. */
    public interface ClientSide {
        /** A body from the server, for this client's registry. */
        void received(ResourceLocation id, String json);

        /** On an integrated server's thread: the insert made on the client thread while this one waits; false if it wasn't. */
        boolean insertWhileServerWaits(Registry<Object> registry, ResourceLocation id, Object celestial);

        /** A body the server took out: out of this client's registry. */
        void removed(ResourceLocation id);

        /** On an integrated server's thread: the removal made on the client thread while this one waits; false if it wasn't. */
        boolean removeWhileServerWaits(Registry<Object> registry, ResourceLocation id);
    }

    public static void setClientSide(ClientSide side) {
        clientSide = side;
    }

    public static void init(IEventBus forge) {
        NET.clientbound(Body.class, Body::encode, Body::decode, Body::handle);
        NET.clientbound(Settings.class, Settings::encode, Settings::decode, Settings::handle);
        NET.clientbound(Removed.class, Removed::encode, Removed::decode, Removed::handle);
        if (!ModPresence.version("genesis").startsWith("1.20.1-0.7.")) return;
        FantasyWorlds.whenAdded(GenesisRuntimePlanets::consider);
        FantasyWorlds.whenDeleting(GenesisRuntimePlanets::forget);
        forge.addListener((ServerStartedEvent e) -> e.getServer().getAllLevels().forEach(GenesisRuntimePlanets::consider));
        forge.addListener((ServerStoppedEvent e) -> {
            ADDED.clear();
            PENDING.clear();
        });
    }

    /** The planets this session made live, by world (for the harness). */
    public static Map<ResourceLocation, JsonObject> addedThisSession() {
        return Map.copyOf(ADDED);
    }

    /**
     * The world {@code id} about to be made (by {@code /planet}) gets {@code body} when it is added, whatever
     * {@code genesis.runtimeWorldPlanets} says. Since 0.1.50.
     */
    static void expect(ResourceLocation id, JsonObject body) {
        PENDING.put(id, body);
    }

    static void unexpect(ResourceLocation id) {
        PENDING.remove(id);
    }

    private static void consider(ServerLevel level) {
        ResourceLocation id = level.dimension().location();
        JsonObject pending = PENDING.remove(id);
        if (FORCED_OFF || !FantasyWorlds.madeByWorldMod(level)) return;
        if (pending == null && !Dimensions.matches(level, CamafyConfig.genesisRuntimeWorldPlanets())) return;
        try {
            MinecraftServer server = level.getServer();
            Registry<Object> registry = server.registryAccess().registry(CELESTIALS).orElse(null);
            if (registry == null) return;
            Path pack = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(PACK);
            Path file = bodyFile(pack, id);
            JsonObject body;
            if (registry.containsKey(id)) {
                JsonObject ours = ADDED.get(id);
                // made again after a delete this session: its file back, so it stays a planet after a restart
                if (ours != null && !Files.exists(file)) write(pack, file, ours);
                return;
            }
            if (pending != null) {
                body = pending;
                write(pack, file, body);
            } else if (Files.exists(file)) {
                if (!server.getPackRepository().getSelectedIds().contains("file/" + PACK)) {
                    Camafy.LOGGER.info("[Camafy] {} stays a plain world: datapack {} is disabled", id, PACK);
                    return;
                }
                body = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            } else {
                body = newBody(Dimensions.kind(level), id, outermostOrbit(pack, SUN) + CamafyConfig.genesisRuntimePlanetSpacing());
                write(pack, file, body);
            }
            if (!LIVE) {
                Camafy.LOGGER.info("[Camafy] {} is a VS Genesis planet from the next start (live insert off; its body: {})", id, file);
                return;
            }
            Object celestial = decode(body, server.registryAccess());
            if (celestial == null) return;
            addLive(server, registry, id, celestial);
            ADDED.put(id, body);
            NET.toAll(new Body(id, body.toString()));
            Camafy.LOGGER.info("[Camafy] {} is a VS Genesis planet (genesis.runtimeWorldPlanets; its body: {})", id, file);
        } catch (IOException | RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] couldn't make {} a Genesis planet", id, e);
        }
    }

    /**
     * A body that is no world (a star): written to the pack and added to the running sky on the server and every client.
     * False when Genesis' registry already has the id or the body doesn't read. Since 0.1.50.
     */
    static boolean publish(MinecraftServer server, ResourceLocation id, JsonObject body) throws IOException {
        Registry<Object> registry = server.registryAccess().registry(CELESTIALS).orElse(null);
        if (registry == null || registry.containsKey(id)) return false;
        Object celestial = decode(body, server.registryAccess());
        if (celestial == null) return false;
        Path pack = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(PACK);
        write(pack, bodyFile(pack, id), body);
        addLive(server, registry, id, celestial);
        ADDED.put(id, body);
        NET.toAll(new Body(id, body.toString()));
        return true;
    }

    /**
     * Takes a body out of the running sky on the server and every client, and its file out of the pack (the body is gone
     * from the next start too). False when Genesis' registry doesn't have it. Since 0.1.50.
     */
    static boolean unpublish(MinecraftServer server, ResourceLocation id) throws IOException {
        Registry<Object> registry = server.registryAccess().registry(CELESTIALS).orElse(null);
        if (registry == null || !registry.containsKey(id)) return false;
        ClientSide client = clientSide;
        boolean done = !server.isDedicatedServer() && client != null && client.removeWhileServerWaits(registry, id);
        if (!done) done = net.camacraft.camafy.world.WorldRemovals.removeEntry(registry, id);
        Path pack = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(PACK);
        Files.deleteIfExists(bodyFile(pack, id));
        ADDED.remove(id);
        NET.toAll(new Removed(id));
        return done;
    }

    /**
     * Rewrites a body's file in the pack (an orbit or size changed by {@code /planet set}): Genesis reads it from the next
     * start; for a body that came from elsewhere (Genesis' own, another datapack) the pack's file overrides it then.
     * Since 0.1.50.
     */
    static Path rewrite(MinecraftServer server, ResourceLocation id, JsonObject body) throws IOException {
        Path pack = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(PACK);
        Path file = bodyFile(pack, id);
        write(pack, file, body);
        if (ADDED.containsKey(id)) ADDED.put(id, body);
        return file;
    }

    /** The body's JSON as this server has it: the pack's file, else what this session added, else null. */
    static @Nullable JsonObject bodyJson(MinecraftServer server, ResourceLocation id) {
        JsonObject added = ADDED.get(id);
        if (added != null) return added.deepCopy();
        Path file = bodyFile(server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(PACK), id);
        try {
            return Files.exists(file) ? JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject() : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static void forget(ServerLevel level) {
        ResourceLocation id = level.dimension().location();
        try {
            Path file = bodyFile(level.getServer().getWorldPath(LevelResource.DATAPACK_DIR).resolve(PACK), id);
            if (Files.deleteIfExists(file)) {
                Camafy.LOGGER.info("[Camafy] world {} deleted: its Genesis body is gone from {} (the running sky keeps it until the"
                        + " server stops)", id, PACK);
            }
        } catch (IOException | RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] couldn't remove {}'s Genesis body", id, e);
        }
    }

    private static void addLive(MinecraftServer server, Registry<Object> registry, ResourceLocation id, Object celestial) {
        ClientSide client = clientSide;
        boolean done = !server.isDedicatedServer() && client != null && client.insertWhileServerWaits(registry, id, celestial);
        if (!done) insert(registry, id, celestial);
    }

    /**
     * Adds {@code value} to a frozen registry under {@code id} unless it is there already (Forge's
     * {@code MappedRegistry.unfreeze}, then frozen again). False when the registry can't take it.
     */
    public static boolean insert(Registry<Object> registry, ResourceLocation id, Object value) {
        if (!(registry instanceof MappedRegistry<Object> mapped)) return false;
        synchronized (registry) {
            if (registry.containsKey(id)) return true;
            mapped.unfreeze();
            try {
                mapped.register(ResourceKey.create(registry.key(), id), value, Lifecycle.stable());
            } finally {
                mapped.freeze();
            }
        }
        return true;
    }

    /** A body from its JSON with Genesis' own codec, or null (logged) when it doesn't read. */
    @SuppressWarnings("unchecked")
    public static @Nullable Object decode(JsonElement json, RegistryAccess access) {
        try {
            Codec<Object> codec = (Codec<Object>) Class.forName("shipwrights.genesis.space.Celestial").getField("CODEC").get(null);
            return codec.parse(RegistryOps.create(JsonOps.INSTANCE, access), json)
                    .resultOrPartial(error -> Camafy.LOGGER.warn("[Camafy] a Genesis body doesn't read: {}", error))
                    .orElse(null);
        } catch (ReflectiveOperationException | LinkageError e) {
            Camafy.LOGGER.warn("[Camafy] VS Genesis' body codec isn't there: {}", e.toString());
            return null;
        }
    }

    private static Path bodyFile(Path pack, ResourceLocation id) {
        return pack.resolve("data").resolve(id.getNamespace()).resolve("genesis").resolve("celestials").resolve(id.getPath() + ".json");
    }

    private static void write(Path pack, Path file, JsonObject body) throws IOException {
        Files.createDirectories(file.getParent());
        Path meta = pack.resolve("pack.mcmeta");
        if (!Files.exists(meta)) Files.writeString(meta, GSON.toJson(packMeta()), StandardCharsets.UTF_8);
        Files.writeString(file, GSON.toJson(body), StandardCharsets.UTF_8);
    }

    static final String SUN = "genesis:sun";

    /** The orbit of the outermost body round {@code parent} in the pack, or Earth's (each new planet goes one spacing further out). */
    private static double outermostOrbit(Path pack, String parent) throws IOException {
        Path data = pack.resolve("data");
        double outermost = EARTH_ORBIT;
        if (!Files.isDirectory(data)) return outermost;
        try (Stream<Path> files = Files.walk(data)) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".json"))::iterator) {
                try {
                    JsonObject orbit = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8))
                            .getAsJsonObject().getAsJsonObject("transformProvider");
                    if (orbit != null && orbit.has("orbitDistance") && orbit.has("parentID") && parent.equals(orbit.get("parentID").getAsString())) {
                        outermost = Math.max(outermost, orbit.get("orbitDistance").getAsDouble());
                    }
                } catch (IOException | RuntimeException ignored) {
                    // an edited file that doesn't read takes no orbit
                }
            }
        }
        return outermost;
    }

    private static JsonObject packMeta() {
        JsonObject pack = new JsonObject();
        pack.addProperty("pack_format", 15);
        pack.addProperty("description", "VS Genesis planets for worlds made while the server ran (Camafy, genesis.runtimeWorldPlanets)");
        JsonObject root = new JsonObject();
        root.add("pack", pack);
        return root;
    }

    /** The body: Earth's for an overworld-kind world, a smaller one with a thinner atmosphere for any other kind. */
    static JsonObject newBody(Dimensions.Kind kind, ResourceLocation id, double distance) {
        long year = Math.round(EARTH_YEAR * Math.pow(distance / EARTH_ORBIT, 1.5));
        boolean earthLike = kind == Dimensions.Kind.OVERWORLD;

        JsonObject orbit = new JsonObject();
        orbit.addProperty("type", "genesis:orbiting");
        orbit.addProperty("parentID", "genesis:sun");
        orbit.addProperty("seed", Math.floorMod(id.hashCode(), 100000));
        orbit.addProperty("orbitDistance", distance);
        orbit.addProperty("orbitTime", year);
        orbit.addProperty("dayLength", 24000);

        JsonObject color = new JsonObject();
        if (earthLike) {
            color.addProperty("type", "genesis:overworld");
        } else {
            int[] rgb = kind == Dimensions.Kind.NETHER ? new int[]{120, 30, 20} : kind == Dimensions.Kind.END ? new int[]{30, 20, 45} : new int[]{60, 60, 70};
            color.addProperty("type", "genesis:rgb");
            color.addProperty("r", rgb[0]);
            color.addProperty("g", rgb[1]);
            color.addProperty("b", rgb[2]);
        }
        JsonObject atmosphere = new JsonObject();
        atmosphere.addProperty("density", earthLike ? 1.0 : 0.4);
        atmosphere.addProperty("thickness", earthLike ? 1.0 : 0.6);
        atmosphere.addProperty("precipitation", earthLike);
        // what breathes there is the world's own business (Camafy's [air]); these are vanilla worlds
        atmosphere.addProperty("isBreathable", true);
        atmosphere.add("color", color);
        JsonObject properties = new JsonObject();
        properties.add("atmosphere", atmosphere);

        JsonObject body = new JsonObject();
        body.addProperty("type", "genesis:body");
        body.addProperty("size", earthLike ? 96 : 64);
        body.addProperty("gravity", 1.0);
        body.add("transformProvider", orbit);
        body.add("properties", properties);
        return body;
    }

    /** A body taken out of the sky ({@code /planet delete}). */
    public record Removed(ResourceLocation id) {
        static void encode(Removed msg, FriendlyByteBuf buf) {
            buf.writeResourceLocation(msg.id);
        }

        static Removed decode(FriendlyByteBuf buf) {
            return new Removed(buf.readResourceLocation());
        }

        static void handle(Removed msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleEither(ctx, () -> {
                ClientSide client = clientSide;
                if (client != null) client.removed(msg.id);
            });
        }
    }

    /** Camafy's settings for every body ({@link CelestialSettings}), as their JSON: the whole set each time. */
    public record Settings(String json) {
        static void encode(Settings msg, FriendlyByteBuf buf) {
            buf.writeUtf(msg.json, 262144);
        }

        static Settings decode(FriendlyByteBuf buf) {
            return new Settings(buf.readUtf(262144));
        }

        static void handle(Settings msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleEither(ctx, () -> CelestialSettings.receive(msg.json));
        }
    }

    /** A body Genesis' registry on the client should have: the world's id and the body as JSON. */
    public record Body(ResourceLocation id, String json) {
        static void encode(Body msg, FriendlyByteBuf buf) {
            buf.writeResourceLocation(msg.id);
            buf.writeUtf(msg.json, 32767);
        }

        static Body decode(FriendlyByteBuf buf) {
            return new Body(buf.readResourceLocation(), buf.readUtf(32767));
        }

        static void handle(Body msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleEither(ctx, () -> {
                ClientSide client = clientSide;
                if (client != null) client.received(msg.id, msg.json);
            });
        }
    }
}
