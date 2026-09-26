/**
 * The only code in Camafy that names Valkyrien Skies classes (the build's
 * {@code checkIsolation} task enforces it). Loaded by name, and only when VS is present.
 *
 * <p>Public pieces, for mods that <b>hard-depend on VS</b>:
 * <ul>
 *   <li>{@link net.camacraft.camafy.compat.vs.impl.VsTyped}: the typed tier, Camafy's helpers
 *   over raw VS types for hot paths.</li>
 *   <li>{@link net.camacraft.camafy.compat.vs.impl.TypedPhysicsHook}: a physics hook given the
 *   raw physics ship, run through Camafy's shared force attachment.</li>
 * </ul>
 * Everything else here is internal. Soft-dependent mods use the parent package only.
 *
 * <p>Linkage policy: VS core <em>api</em> types and the VS mod's public helpers only; nothing
 * from VS core's internal or impl packages is named, so VS updates that keep the api stable
 * can't break Camafy's linkage.
 */
package net.camacraft.camafy.compat.vs.impl;
