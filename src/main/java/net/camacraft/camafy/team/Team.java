package net.camacraft.camafy.team;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.Objects;

/**
 * One team as its provider sees it. Two teams are the same team when their {@code provider} and {@code id} are equal;
 * the name and colour are for showing it and may change. Since 0.1.65.
 *
 * @param provider the id the providing mod registered with {@link Teams#register}
 * @param id       stable within the provider and across restarts where the team itself lasts (a faction's id; a
 *                 match team's is only stable for its match), e.g. {@code faction/<uuid>}, {@code <game>/<team>}
 * @param kind     what the team is
 * @param name     the team's name as players see it
 * @param colour   0xRRGGBB for chat tags and HUD marks
 */
public record Team(ResourceLocation provider, String id, TeamKind kind, Component name, int colour) {
    public Team {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(name, "name");
    }

    /** Provider and id, which is all that identifies a team (a renamed faction is the same team). */
    public String key() {
        return provider + "#" + id;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Team t && provider.equals(t.provider) && id.equals(t.id);
    }

    @Override
    public int hashCode() {
        return 31 * provider.hashCode() + id.hashCode();
    }
}
