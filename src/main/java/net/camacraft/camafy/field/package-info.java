/**
 * Fields (0.1.100): areas of a world a server shows players as an animated wall, such as the shrinking zone of a
 * last-one-standing game, a safe area or a capture area.
 *
 * <ul>
 *   <li>{@link net.camacraft.camafy.field.Fields} is the whole API for a host: show a {@link net.camacraft.camafy.field.Field}
 *       to players or to everyone in a world, move it, hide it, list it.</li>
 *   <li>{@link net.camacraft.camafy.field.Field} is one field: its shape (a circle or a box), its heights, its colour,
 *       its screen tint, its style and its move (to a target between two game times, which the client works out
 *       frame by frame).</li>
 *   <li>{@link net.camacraft.camafy.field.FieldNet} is the channel {@code camafy:field}, clientbound only, optional on
 *       both sides.</li>
 *   <li>The client half is {@code client.field}: the wall drawn at {@code RenderLevelStageEvent.Stage.AFTER_WEATHER},
 *       where the game draws its world border, and the screen tint.</li>
 * </ul>
 *
 * <p>A field has no effect on the world (no collision, no damage). One switch: {@code [fields] enabled} in
 * camafy-common.toml or {@code -Dcamafy.fields=false}. Nothing here names a client class outside the messages'
 * handlers, so the package loads on a dedicated server.
 */
package net.camacraft.camafy.field;
