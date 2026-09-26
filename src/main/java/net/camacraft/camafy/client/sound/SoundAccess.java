package net.camacraft.camafy.client.sound;

import com.mojang.blaze3d.audio.Channel;
import net.camacraft.camafy.Camafy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import javax.annotation.Nullable;
import java.lang.reflect.Field;

/**
 * The three private fields that stand between a mod and the game's OpenAL sources, read by
 * reflection instead of accessor mixins so that mods depending on Camafy need no mixin setup.
 * Names are SRG, which {@link ObfuscationReflectionHelper} maps to whatever the running game
 * uses (SRG in a real install, Mojang names in a dev run).
 * <ul>
 *   <li>{@code SoundManager.soundEngine}, {@code f_120349_}</li>
 *   <li>{@code SoundEngine.channelAccess}, {@code f_120224_}: its public {@code executeOnChannels}
 *       runs code on the sound engine's own thread with every live channel</li>
 *   <li>{@code Channel.source}, {@code f_83642_}: the OpenAL source id</li>
 * </ul>
 * If any lookup fails (a Forge or Minecraft change), it is logged once and audio effects become
 * a no-op rather than an error.
 */
final class SoundAccess {
    @Nullable
    private static final Field SOUND_ENGINE;
    @Nullable
    private static final Field CHANNEL_ACCESS;
    @Nullable
    private static final Field SOURCE;

    static {
        Field engine = null, access = null, source = null;
        try {
            engine = ObfuscationReflectionHelper.findField(SoundManager.class, "f_120349_");
            access = ObfuscationReflectionHelper.findField(SoundEngine.class, "f_120224_");
            source = ObfuscationReflectionHelper.findField(Channel.class, "f_83642_");
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("Camafy audio effects are unavailable: the sound engine's fields could not be found", e);
            engine = access = source = null;
        }
        SOUND_ENGINE = engine;
        CHANNEL_ACCESS = access;
        SOURCE = source;
    }

    private SoundAccess() {}

    static boolean available() {
        return SOURCE != null;
    }

    /** The live channel set of the game's sound engine, or null if it can't be reached. */
    @Nullable
    static ChannelAccess channelAccess() {
        if (SOUND_ENGINE == null || CHANNEL_ACCESS == null) return null;
        try {
            SoundManager manager = Minecraft.getInstance().getSoundManager();
            if (manager == null) return null;
            Object engine = SOUND_ENGINE.get(manager);
            return engine == null ? null : (ChannelAccess) CHANNEL_ACCESS.get(engine);
        } catch (IllegalAccessException | RuntimeException e) {
            return null;
        }
    }

    /** The channel's OpenAL source id, or 0 if it can't be read. */
    static int source(Channel channel) {
        if (SOURCE == null) return 0;
        try {
            return SOURCE.getInt(channel);
        } catch (IllegalAccessException | RuntimeException e) {
            return 0;
        }
    }
}
