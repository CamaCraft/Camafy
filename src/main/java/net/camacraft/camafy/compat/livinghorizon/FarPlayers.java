package net.camacraft.camafy.compat.livinghorizon;

import net.camacraft.camafy.social.Vanish;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Set;

/**
 * Living Horizon (players and their mounts drawn past the game's entity range) on a server of the pack (patch
 * {@code living_horizon_pack}, switch {@code -Dcamafy.livingHorizonPack=false}). The mod sends every player's place to
 * everyone, from the entity as it is (a rider of a ship's seat where the ship is, which needs nothing):
 * <ul>
 *   <li>a player hidden by {@link Vanish} would be drawn far off: left out;</li>
 *   <li>a mount is sent with everything it saves (the chest of a boat or a donkey, its owner): only what it looks like.</li>
 * </ul>
 *
 * @since 0.1.167
 */
public final class FarPlayers {
    /** What an entity saves that says nothing about its looks: what it holds, whose it is, what other mods keep in it. */
    private static final Set<String> PRIVATE = Set.of("Items", "Inventory", "Owner", "OwnerUUID", "LoveCause", "Brain", "Attributes", "ActiveEffects",
            "ForgeData", "ForgeCaps", "LootTable", "LootTableSeed", "Command", "LastOutput", "Leash", "Passengers");

    private FarPlayers() {}

    /** The players nobody is to see from afar, added to the names the mod leaves out. */
    public static void leaveOut(List<ServerPlayer> online, Set<String> hidden) {
        if (!Vanish.available()) return;
        for (ServerPlayer p : online) if (Vanish.isVanished(p)) hidden.add(p.getScoreboardName());
    }

    /** A mount as the clients are sent it. */
    public static CompoundTag looks(CompoundTag saved) {
        for (String key : PRIVATE) saved.remove(key);
        return saved;
    }
}
