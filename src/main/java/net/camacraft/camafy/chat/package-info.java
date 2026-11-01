/**
 * Local text chat (0.1.65): talk and shout ranges, faction and team channels, a match's spectators among themselves,
 * channel tags and prefixes, {@code /ch}; deaths, joins and leaves stay server-wide and an advancement's line goes only
 * to players nearby. {@link net.camacraft.camafy.chat.LocalChat} decides who gets each player chat message and sends it
 * with vanilla's own per-player send, still signed; a mod with chat rules of its own (Game Start) plugs in a
 * {@link net.camacraft.camafy.chat.ChatRouter}. Server logic on common classes only (the channel key is
 * {@code client.chat}), so it works with Camafy on the server alone. Switch: {@code [chat] localChat} in
 * camafy-common.toml (read live), {@code -Dcamafy.localChat=false}; {@code -Dcamafy.chatRouting=false} leaves the
 * mixins out altogether.
 */
package net.camacraft.camafy.chat;
