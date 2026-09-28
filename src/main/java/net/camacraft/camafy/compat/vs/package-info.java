/**
 * Valkyrien Skies utilities shared by every Camacraft mod, so the mods stop carrying their own
 * copies of the same integration (and stop fighting over the same hooks).
 *
 * <h2>Entry points</h2>
 * <ul>
 *   <li>{@link net.camacraft.camafy.compat.vs.Ships}: world queries (which ship manages a
 *   position, which ships a box touches, ship-aware raycasts, block mass, VS gravity).</li>
 *   <li>{@link net.camacraft.camafy.compat.vs.ShipRef}: one ship, by id. Transforms, bounds,
 *   motion, contacts, snapshots.</li>
 *   <li>{@link net.camacraft.camafy.compat.vs.ShipEntities}: how VS carries entities (drag
 *   state, keeping a rider attached, the ship an entity stands on).</li>
 *   <li>{@link net.camacraft.camafy.compat.vs.ShipForces}: pushing ships, through one shared
 *   physics hook.</li>
 *   <li>{@link net.camacraft.camafy.compat.vs.ShipCollisions}: what ships hit (terrain, other
 *   ships) as VS's physics reports it, gathered once per server tick for every mod.</li>
 *   <li>{@link net.camacraft.camafy.compat.vs.ShipJoints}: glue, a ship held to the ground or to
 *   another ship by a joint in VS's physics until it is pulled apart hard enough.</li>
 * </ul>
 *
 * <h2>Rules every method follows</h2>
 * <ul>
 *   <li><b>Safe without VS.</b> Nothing here names a VS class, so these classes load in any
 *   pack. With VS absent every call answers null, empty, false, the identity or plain vanilla
 *   behaviour, as documented per method.</li>
 *   <li><b>Fails soft.</b> The first exception thrown from inside VS (a changed signature
 *   after an update, say) is logged once and switches that area off for the session; later
 *   calls return their fallback. Exceptions thrown by <em>your</em> callbacks are passed back
 *   to you untouched and never switch anything off.</li>
 *   <li><b>Loaded ships in the level's own dimension</b> unless a method's name ends in
 *   {@code Any}. VS's own helpers mostly search every ship in every dimension, including ships
 *   that aren't loaded (on a server those are only saved data), which is rarely what a caller
 *   wants and was the cause of several past bugs.</li>
 *   <li><b>Units.</b> Positions and lengths in blocks (= metres); velocities in metres per
 *   second unless the name says per tick; angular velocity in radians per second; mass in
 *   kilograms; forces in newtons; impulses in newton-seconds.</li>
 *   <li><b>Spaces.</b> "World" is where things are drawn and where entities live. "Ship" (or
 *   shipyard) space is where a ship's blocks really are: block positions, raycast hit
 *   positions and hit faces on a ship are all in ship space.</li>
 *   <li><b>Threads.</b> Call from the thread that owns the level (server thread for a
 *   {@code ServerLevel}, client thread for a {@code ClientLevel}). Hand
 *   {@link net.camacraft.camafy.compat.vs.ShipSnapshot}s to other threads, never live refs.
 *   Physics-thread code goes through {@link net.camacraft.camafy.compat.vs.PhysicsHook}.</li>
 * </ul>
 *
 * <p>Mods that hard-depend on VS and need raw VS types on hot paths can use the typed tier,
 * {@code net.camacraft.camafy.compat.vs.impl.VsTyped}, which shares the implementation (and
 * the one force hook) with this facade.
 */
package net.camacraft.camafy.compat.vs;
