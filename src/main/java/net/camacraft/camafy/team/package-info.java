/**
 * Who is on whose team, for every mod: the one place voice chat, text chat and anything else that treats team mates
 * differently asks, so none of them compiles against the mods that make the teams.
 *
 * <ul>
 *   <li>A mod that makes teams implements {@link net.camacraft.camafy.team.TeamProvider} and registers it with
 *       {@link net.camacraft.camafy.team.Teams#register} (CamaCraft Frontiers: factions; Game Start: match teams,
 *       a match's eliminated players and its lobby parties). Whenever a player's membership changes it calls
 *       {@link net.camacraft.camafy.team.Teams#changed}.</li>
 *   <li>A mod that uses teams asks {@link net.camacraft.camafy.team.Teams#of} for the team that counts right now (the
 *       highest priority answer: a match beats a faction), {@link net.camacraft.camafy.team.Teams#all} for every
 *       affiliation, {@link net.camacraft.camafy.team.Teams#onlineMembers} for the team's players, and listens with
 *       {@link net.camacraft.camafy.team.Teams#listen}.</li>
 * </ul>
 *
 * <p>Server logic on common classes only: no client classes, no network channel, no content, so it works with Camafy
 * on the server alone. Server thread only. Since 0.1.65.
 */
package net.camacraft.camafy.team;
