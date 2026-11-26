package net.camacraft.camafy.social;

import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * The mod that keeps players' parties (CamaCraft Social: network-wide, on the shared storage), registered with
 * {@link Parties#register}. Every answer is what this server knows now and never waits: a party with a member online
 * here is known for sure; one whose members are all elsewhere may be known from the storage's cache, or not at all.
 * Server thread. Since 0.1.125.
 */
public interface PartyProvider {
    /** The party {@code player} is in, or null. */
    @Nullable
    Parties.Party partyOf(UUID player);
}
