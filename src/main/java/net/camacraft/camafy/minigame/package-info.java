/**
 * The minigame bridge: a contract between mods that <em>are</em> minigames (MKW Mobility's kart
 * race) and mods that <em>host</em> them (Game Start's lobby, join signs, component store, stats
 * and scoreboards), so neither has to compile against the other.
 *
 * <ul>
 *   <li>A minigame implements {@link net.camacraft.camafy.minigame.MinigameProvider} and calls
 *       {@link net.camacraft.camafy.minigame.Minigames#register} from its mod constructor or
 *       common setup.</li>
 *   <li>A host reads {@link net.camacraft.camafy.minigame.Minigames#all()} when a server starts
 *       (all mod loading is over by then), offers each provider as a playable game type, and
 *       drives it through a {@link net.camacraft.camafy.minigame.MinigameSession} it implements
 *       itself.</li>
 * </ul>
 *
 * <p>Everything here is server logic on common classes: no client classes, no network channel,
 * no content. It works with Camafy installed on the server only, which is how Game Start runs
 * (vanilla clients join it).
 *
 * <p>Threading: {@link net.camacraft.camafy.minigame.Minigames} may be written during parallel
 * mod loading; every other call, in either direction, happens on the server thread.
 */
package net.camacraft.camafy.minigame;
