package net.camacraft.camafy.mixin.bans;

import net.camacraft.camafy.bans.BanRecipes;
import net.minecraft.network.protocol.game.ClientboundUpdateRecipesPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * The server syncs the whole recipe set even while recipes are banned (0.1.71): the packet is built from
 * {@code RecipeManager.getRecipes()}, which the ban filter answers without the banned recipes, so the server-side
 * constructor is given the manager's recipes as loaded instead. A client then filters by the list its server sends
 * ({@code bans.BanRecipes}), and a ban or an unban never needs the packet resent (JEI starts over on every recipes
 * update). The client's own constructor, from the network, is untouched.
 */
@Mixin(ClientboundUpdateRecipesPacket.class)
public abstract class ClientboundUpdateRecipesPacketBansMixin {
    @Shadow
    @Final
    @Mutable
    private List<Recipe<?>> recipes;

    @Inject(method = "<init>(Ljava/util/Collection;)V", at = @At("RETURN"))
    private void camafy$sendTheWholeSet(Collection<Recipe<?>> given, CallbackInfo ci) {
        if (!BanRecipes.active()) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        Collection<Recipe<?>> raw = BanRecipes.rawRecipes(server.getRecipeManager());
        if (raw.size() > recipes.size()) recipes = new ArrayList<>(raw);
    }
}
