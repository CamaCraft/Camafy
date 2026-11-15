package net.camacraft.camafy.client.texture;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.MetadataSectionSerializer;
import net.minecraft.server.packs.resources.IoSupplier;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The textures {@link Recolours} makes, served as a resource pack. The game opens its packs anew on every resource
 * reload (start-up, F3+T, a resource pack switched), so each opening makes the textures once, from the mods' jars
 * as they are then, the first time the game asks this pack for anything.
 */
final class RecolourPackResources implements PackResources {
    private final String id;
    private volatile Map<ResourceLocation, byte[]> files;

    RecolourPackResources(String id) {
        this.id = id;
    }

    private Map<ResourceLocation, byte[]> files() {
        Map<ResourceLocation, byte[]> f = files;
        if (f == null) {
            synchronized (this) {
                f = files;
                if (f == null) files = f = Recolours.make();
            }
        }
        return f;
    }

    @Override
    public IoSupplier<InputStream> getRootResource(String... path) {
        return null;
    }

    @Override
    public IoSupplier<InputStream> getResource(PackType type, ResourceLocation location) {
        if (type != PackType.CLIENT_RESOURCES) return null;
        byte[] bytes = files().get(location);
        return bytes == null ? null : () -> new ByteArrayInputStream(bytes);
    }

    @Override
    public void listResources(PackType type, String namespace, String path, ResourceOutput output) {
        if (type != PackType.CLIENT_RESOURCES) return;
        String prefix = path.endsWith("/") ? path : path + "/";
        for (Map.Entry<ResourceLocation, byte[]> e : files().entrySet()) {
            ResourceLocation location = e.getKey();
            if (!location.getNamespace().equals(namespace) || !location.getPath().startsWith(prefix)) continue;
            byte[] bytes = e.getValue();
            output.accept(location, () -> new ByteArrayInputStream(bytes));
        }
    }

    @Override
    public Set<String> getNamespaces(PackType type) {
        Set<String> namespaces = new HashSet<>();
        if (type == PackType.CLIENT_RESOURCES) for (ResourceLocation location : files().keySet()) namespaces.add(location.getNamespace());
        return namespaces;
    }

    @Override
    public <T> T getMetadataSection(MetadataSectionSerializer<T> serializer) {
        return null;
    }

    @Override
    public String packId() {
        return id;
    }

    @Override
    public boolean isBuiltin() {
        return true;
    }

    @Override
    public void close() {
        // nothing to release: the textures are byte arrays, gone with this pack when the next reload opens a new one
    }
}
