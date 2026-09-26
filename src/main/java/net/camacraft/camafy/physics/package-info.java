/**
 * Dist-neutral collision and physics helpers shared by the movement mods: vanilla-exact fall
 * maths, cheap raycasts, collision probes, impact and bounce maths, and passenger stacks.
 * Speeds are metres per second unless a name says blocks per tick; convert with
 * {@link net.camacraft.camafy.util.math.Units}. Mod-specific rules (damage thresholds, which
 * blocks bounce) stay in the mods.
 */
package net.camacraft.camafy.physics;
