/**
 * The client half of local weather ({@code net.camacraft.camafy.weather}): how weather types look
 * and sound. Register a {@link net.camacraft.camafy.client.weather.WeatherRenderer} per type with
 * {@link net.camacraft.camafy.client.weather.ClientWeathers#register}; every hook defaults to
 * nothing. {@link net.camacraft.camafy.client.weather.PrecipitationSheet} draws vanilla-style
 * rain/snow sheets with your own texture, {@link net.camacraft.camafy.client.weather.AmbientSound}
 * is a loop heard from a distance, {@link net.camacraft.camafy.client.weather.ShaderPacks} says
 * whether an Oculus/Iris pack is on.
 *
 * <p>Shader packs (Oculus/Iris): the rain level at the camera feeds the pack's {@code rainStrength}
 * (Oculus reads {@code level.getRainLevel}); sheets drawn in {@code renderPrecipitation} and Camafy's
 * per-position rain are drawn inside Oculus's weather phase (set within {@code renderSnowAndRain}),
 * so the pack's weather program draws them like vanilla rain; particles, overlays, fog distance and
 * fog/sky colours reach the pack through vanilla's uniforms, which packs may ignore (many draw their
 * own sky and fog); {@code renderPostEffect} is skipped while a pack is on.
 */
package net.camacraft.camafy.client.weather;
