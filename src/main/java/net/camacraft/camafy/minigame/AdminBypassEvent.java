package net.camacraft.camafy.minigame;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.Event;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Posted on Forge's bus (server thread) when a staff member's {@code /adminbypass} goes on or off ({@link AdminBypass}),
 * so a mod with an admin mode of its own can follow it: one command, every bypass. A listener switches its own mode to
 * {@link #on()} for {@link #player()} and names what it changed with {@link #changed(Component)}; the command's answer
 * lists those names ("Also on: ..."). {@link Cause#LOGOUT} is the player leaving with the bypass on (it ends then); a
 * listener should also end its mode when the player no longer has the bypass's permission, which posts nothing.
 * @since 0.1.152
 */
public final class AdminBypassEvent extends Event {
    public enum Cause { COMMAND, LOGOUT }

    private final ServerPlayer player;
    private final boolean on;
    private final Cause cause;
    private final List<Component> changed = new ArrayList<>();

    public AdminBypassEvent(ServerPlayer player, boolean on, Cause cause) {
        this.player = player;
        this.on = on;
        this.cause = cause;
    }

    public ServerPlayer player() {
        return player;
    }

    /** Whether the bypass is now on. */
    public boolean on() {
        return on;
    }

    public Cause cause() {
        return cause;
    }

    /** A listener's own mode went on (or off) with the bypass: its name for the command's answer. */
    public void changed(Component what) {
        changed.add(what);
    }

    /** What the listeners changed, in the order they said it. */
    public List<Component> changedList() {
        return Collections.unmodifiableList(changed);
    }
}
