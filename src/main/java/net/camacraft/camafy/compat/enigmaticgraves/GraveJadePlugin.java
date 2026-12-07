package net.camacraft.camafy.compat.enigmaticgraves;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import snownee.jade.api.EntityAccessor;
import snownee.jade.api.IEntityComponentProvider;
import snownee.jade.api.IServerDataProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaCommonRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;
import snownee.jade.api.config.IPluginConfig;

/**
 * Jade's side of {@link GraveTooltips} (0.1.143, patch {@code grave_tooltips}): Jade finds this plugin by its annotation
 * when it and Enigmatic Graves are both installed; nothing else in Camafy touches this class, so Camafy runs without
 * Jade. The provider can be switched off in Jade's settings ("Camafy: grave info").
 */
@WailaPlugin("enigmaticgraves")
public final class GraveJadePlugin implements IWailaPlugin {
    static final ResourceLocation UID = new ResourceLocation("camafy", "grave_info");

    @Override
    public void register(IWailaCommonRegistration registration) {
        Class<? extends Entity> grave = graveClass();
        if (grave != null && GraveTooltips.on()) registration.registerEntityDataProvider(Data.INSTANCE, grave);
    }

    @Override
    public void registerClient(IWailaClientRegistration registration) {
        Class<? extends Entity> grave = graveClass();
        if (grave != null && GraveTooltips.on()) registration.registerEntityComponent(Lines.INSTANCE, grave);
    }

    @SuppressWarnings("unchecked")
    private static Class<? extends Entity> graveClass() {
        try {
            Class<?> c = Class.forName(GraveAccess.GRAVE_CLASS);
            return Entity.class.isAssignableFrom(c) ? (Class<? extends Entity>) c : null;
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }

    private enum Data implements IServerDataProvider<EntityAccessor> {
        INSTANCE;

        @Override
        public void appendServerData(CompoundTag data, EntityAccessor accessor) {
            GraveTooltips.serverData(data, accessor.getEntity());
        }

        @Override
        public ResourceLocation getUid() {
            return UID;
        }
    }

    private enum Lines implements IEntityComponentProvider {
        INSTANCE;

        @Override
        public void appendTooltip(ITooltip tooltip, EntityAccessor accessor, IPluginConfig config) {
            for (Component line : GraveTooltips.lines(accessor.getEntity(), accessor.getPlayer(), accessor.getServerData())) {
                tooltip.add(line);
            }
        }

        @Override
        public ResourceLocation getUid() {
            return UID;
        }
    }
}
