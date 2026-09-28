/**
 * Local weather: weather that happens in places, in vanilla's style. Camafy is the framework; the
 * weathers themselves come from other mods.
 *
 * <h2>Model</h2>
 * <ul>
 *   <li>A {@link net.camacraft.camafy.weather.WeatherType} is registered by a mod
 *   ({@link net.camacraft.camafy.weather.Weathers#register}). Its cells are circles (every height,
 *   or a band of heights) with an intensity that is fade × strength × a smooth falloff over the outer
 *   part of the radius. They live for a duration, fade in and out, and may drift (randomly, or with
 *   the base wind).</li>
 *   <li>Each dimension has any number of cells, saved with it ({@code data/camafy_weather.dat}) and
 *   indexed on a 128-block grid, so a per-position query reads one bucket.</li>
 *   <li><b>Overlap:</b> cells are layered in ascending priority. A cell either replaces what is
 *   below it (rain, thunder, darkening; blended by its intensity, so its edge is a smooth transition,
 *   and at full intensity the highest priority wins) or, for {@code overlay()} types, adds to it (the
 *   larger of the two). What falls (rain, snow, nothing) is decided by the highest-priority cell that
 *   is at least half strength there.</li>
 *   <li><b>Background:</b> wherever no cell is, vanilla's global clear/rain/thunder cycle is the
 *   weather, and vanilla's {@code /weather clear|rain|thunder} controls it as always.
 *   {@link net.camacraft.camafy.weather.BackgroundMode#OFF} stops the cycle from starting weather on
 *   its own, so all natural weather comes from cells.</li>
 * </ul>
 *
 * <h2>How vanilla follows the cells</h2>
 * Vanilla asks two kinds of weather question. {@code isRainingAt(pos)} has a position; Camafy
 * answers it for that position. {@code getRainLevel}, {@code getThunderLevel}, {@code isRaining} and
 * {@code isThundering} have none; Camafy answers them for the level's current <em>weather
 * context</em>:
 * <ul>
 *   <li>Server, ticking a chunk: its centre. Lightning is struck only in chunks under thunder (and
 *   then where {@code isRainingAt} is true, so lightning rods and skeleton-horse traps work
 *   locally). Snow layers, ice and cauldrons follow the chunk's weather, and mob spawning sees local
 *   thunder's darkness.</li>
 *   <li>Server, ticking an entity: its position (bees and foxes seek shelter; tridents channel only
 *   in local thunder; {@code isInRain}, riptide and fire go by {@code isRainingAt}).</li>
 *   <li>Server, a scheduled block tick: the block (fire burns out in local rain).</li>
 *   <li>Server, nothing being ticked (vanilla's weather cycle, sleeping, the weather sent at login,
 *   and any mod's level-wide check): the background. Mods that want the weather somewhere ask
 *   {@link net.camacraft.camafy.weather.Weathers#at} or wrap a call in
 *   {@link net.camacraft.camafy.weather.Weathers#withContext}.</li>
 *   <li>Client: the camera. The sky, clouds, fog colour, lightmap and sun/moon/star visibility darken
 *   by the <em>sky darkening</em> there, so a type can rain under a blue sky. Vanilla's rain and snow
 *   sheet, splashes and rain sounds are drawn per position whenever a cell is within reach of them
 *   (with vanilla's textures, snow in cold biomes, and cells fading out across their edges). Shader
 *   packs' {@code rainStrength} is the rain level at the camera. A mod asking the client
 *   "is it raining?" gets the answer at the player.</li>
 * </ul>
 * Supporting pieces: {@link net.camacraft.camafy.weather.Shelter} (under a roof, a tree or a
 * Valkyrien Skies ship?), {@link net.camacraft.camafy.weather.Wind} (base wind plus cells, with
 * Camafy's optional push for projectiles, items, boats and players), per-entity effects and cell
 * tickers on the server, and {@link net.camacraft.camafy.weather.WeatherEvent}s.
 *
 * <h2>Sleeping</h2>
 * Vanilla lets players sleep in the day during a (global) thunderstorm. With cells, the bed's own
 * weather decides: vanilla's own darkness sum ({@code isDay}) with the rain and thunder at the bed,
 * where a cell covers it (elsewhere vanilla decides). Sleeping through the night still resets the
 * background as vanilla does, and ends the cells covering a sleeper whose type is
 * {@code clearedBySleep} (by default the ones that rain or thunder). Storms nobody slept under carry
 * on: the weather is local.
 *
 * <h2>Sync</h2>
 * One optional channel, {@code camafy:weather}. Each player gets the cells within the server's view
 * distance (plus a margin), when they start, change, end or come into range; clients move and fade
 * them in step between updates. Vanilla clients (server-only mods) and Camafy clients on servers
 * without Camafy both still connect.
 */
package net.camacraft.camafy.weather;
