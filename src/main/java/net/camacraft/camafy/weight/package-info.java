/**
 * Camafy's weight system: how heavy entities and items are, in kilograms, for every entity in the
 * game. Moved here from WeightRS so WeightRS (ship physics) and Full Stop (collisions) share one
 * model instead of disagreeing about how heavy a cow is.
 *
 * <ul>
 *   <li>{@link net.camacraft.camafy.weight.Weights}: the API (entity, item and block masses).</li>
 *   <li>{@link net.camacraft.camafy.weight.EntityWeightProvider}: let a mod weigh its own entities.</li>
 *   <li>{@link net.camacraft.camafy.weight.WeightSources}: plug in block masses (Valkyrien Skies)
 *   without this package depending on VS.</li>
 *   <li>{@link net.camacraft.camafy.weight.WeightConfig}: {@code config/camafy-weight.toml}.</li>
 * </ul>
 *
 * What the weight DOES stays with each mod: WeightRS turns it into forces on ships, Full Stop into
 * impacts and damage.
 */
package net.camacraft.camafy.weight;
