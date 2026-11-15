package net.camacraft.camafy.screen;

import net.minecraftforge.eventbus.api.Event;

/**
 * Posted on Forge's bus for every {@link ScreenEvent} of every screen, after the session's own handler: for mods and
 * KubeJS scripts that listen to screens they did not open ({@code ForgeEvents.onEvent('net.camacraft.camafy.screen.ServerScreenEvent', e => ...)}).
 * Server thread; not cancellable (the handler has already run).
 *
 * @since 0.1.95
 */
public final class ServerScreenEvent extends Event {
    private final ScreenEvent event;

    public ServerScreenEvent(ScreenEvent event) {
        this.event = event;
    }

    public ScreenEvent get() {
        return event;
    }

    public ScreenEvent.Kind kind() {
        return event.kind();
    }

    public String screen() {
        return event.screen();
    }

    public String element() {
        return event.element();
    }
}
