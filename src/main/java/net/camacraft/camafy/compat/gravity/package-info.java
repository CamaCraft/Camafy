/**
 * Gravity-mod integration with the dependency inverted: Camafy defines
 * {@link net.camacraft.camafy.compat.gravity.GravityProvider}, the gravity mod implements it and
 * registers itself, and everything else asks {@link net.camacraft.camafy.compat.gravity.Gravity},
 * which answers for vanilla gravity until (and unless) a provider is registered. Nothing in this
 * package names a gravity mod's classes.
 */
package net.camacraft.camafy.compat.gravity;
