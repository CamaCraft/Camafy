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
 * can't break Camafy's linkage. One exception: VS 2.4.11 has joints only in core's
 * {@code internal.joints} package (there is no api for them), so {@code ShipJointRegistry}
 * names those, and only it; the facade guards it with a switch of its own.
 */
package net.camacraft.camafy.compat.vs.impl;
