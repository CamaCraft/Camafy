package net.camacraft.camafy.team;

/**
 * What a {@link Team} is, so a user can treat kinds differently (a faction's voice reaches 128 blocks without a radio,
 * a match team's reaches everywhere; a match's eliminated players talk only among themselves). Since 0.1.65.
 */
public enum TeamKind {
    /** A lasting group players choose to belong to (CamaCraft Frontiers' factions). */
    FACTION,
    /** A side in a running match (Game Start). */
    MATCH_TEAM,
    /** A running match's eliminated players and spectators (Game Start). */
    MATCH_SPECTATORS,
    /** A group that queues into games together (Game Start's lobby parties). */
    PARTY
}
