/**
 * Regions (0.1.134): one kind of named area for every mod that keeps places with rules.
 *
 * <ul>
 *   <li>{@link net.camacraft.camafy.region.Region} is a shape in a world's coordinates (box, cylinder, sphere, the whole
 *       world) with {@code contains}, bounds and a JSON form.</li>
 *   <li>{@link net.camacraft.camafy.region.Area} is a named shape of one world with a priority; it judges places in
 *       world space (a ship's blocks and riders where the ship is) and picks the highest of overlapping areas. Since
 *       0.1.143 an area may belong to a Valkyrien Skies ship instead ({@code Area.ofShip}): its shape in the ship's own
 *       coordinates, judged in the ship's frame, so it goes wherever the ship goes.</li>
 *   <li>{@link net.camacraft.camafy.region.RegionSelections} is the staff's selection tool (two clicks for a box,
 *       outlined for its holder alone) and the outline of any region for one player.</li>
 * </ul>
 *
 * <p>Library code: nothing happens until a mod makes areas or hands out the tool (CamaCraft Essentials' safe areas and
 * jails). What an area means (no PvP, a jail's walls) is the mod's that keeps it.
 */
package net.camacraft.camafy.region;
