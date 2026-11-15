/**
 * The client half of fields (0.1.100, {@code net.camacraft.camafy.field}): {@link net.camacraft.camafy.client.field.FieldsClient}
 * keeps what the server sends over {@code camafy:field}, {@link net.camacraft.camafy.client.field.FieldRenderer} draws
 * the energy wall where the game draws its world border, {@link net.camacraft.camafy.client.field.FieldTint} tints the
 * screen while the camera is on a field's wrong side, {@link net.camacraft.camafy.client.field.FieldClientConfig} is
 * {@code [fields]} in camafy-client.toml (detail, the tint, opacity). No mixin: Forge's {@code RenderLevelStageEvent}
 * and a HUD layer.
 */
package net.camacraft.camafy.client.field;
