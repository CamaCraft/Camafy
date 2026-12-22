package net.camacraft.camafy.client.compat.jei.start;

import net.minecraft.client.Minecraft;

/**
 * Whether the server's own rules are in since the login: its enchantment rules and its item bans. JEI works out what an
 * anvil makes and which items it lists from them, and starts on the recipes' and tags' packets, which come before.
 */
public final class ServerRules {
    /** A server without Camafy sends none. */
    private static final long LIMIT_NS = 1_500_000_000L;

    private static boolean enchantments;
    private static boolean bans;

    private ServerRules() {
    }

    public static void login() {
        enchantments = false;
        bans = false;
    }

    public static void enchantmentsArrived() {
        enchantments = true;
    }

    public static void bansArrived() {
        bans = true;
    }

    static boolean settled(long since) {
        return enchantments && bans || System.nanoTime() - since > LIMIT_NS;
    }

    /** The game thread, about to start JEI on the spot: takes in what the server has sent up to its rules. */
    static void await() {
        Minecraft minecraft = Minecraft.getInstance();
        if (JeiBeside.onWorker() || !minecraft.isSameThread() || minecraft.getConnection() == null || enchantments && bans) return;
        long since = System.nanoTime();
        minecraft.managedBlock(() -> settled(since));
    }
}
