package net.camacraft.camafy.mixin.client.bans;

import net.camacraft.camafy.client.bans.BannableTab;
import net.camacraft.camafy.client.bans.BansClient;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collection;
import java.util.Set;

/**
 * The {@code creative} kind of an item ban (0.1.70): once a creative tab has built its contents (vanilla's generator,
 * every mod's additions through Forge's event, the search set), the two sets as built are kept on the tab and the
 * banned stacks taken out of what the tab shows; {@link #camafy$refilter()} does the same again from the kept sets
 * whenever the ban list changes, so a ban or an unban needs no rebuild (in the pack a rebuild with the same parameters
 * returns at once from a cache, and neither Forge's tab-contents event nor this injection runs again). A plain TAIL
 * injection, nothing redirected.
 */
@Mixin(CreativeModeTab.class)
public abstract class CreativeModeTabBansMixin implements BannableTab {
    @Shadow
    private Collection<ItemStack> displayItems;
    @Shadow
    private Set<ItemStack> displayItemsSearchTab;

    @Shadow
    public abstract void rebuildSearchTree();

    @Unique
    private Collection<ItemStack> camafy$builtDisplay;
    @Unique
    private Set<ItemStack> camafy$builtSearch;

    @Inject(method = "buildContents", at = @At("TAIL"))
    private void camafy$afterBuild(CreativeModeTab.ItemDisplayParameters params, CallbackInfo ci) {
        camafy$builtDisplay = displayItems;
        camafy$builtSearch = displayItemsSearchTab;
        camafy$refilter();
    }

    @Override
    public boolean camafy$refilter() {
        if (camafy$builtDisplay == null || camafy$builtSearch == null) return false;
        BansClient.Filtered filtered = BansClient.filterTab(camafy$builtDisplay, camafy$builtSearch);
        if (filtered == null) {
            // nothing banned from this tab: show it as built (back from an earlier filtering if there was one)
            if (displayItems == camafy$builtDisplay && displayItemsSearchTab == camafy$builtSearch) return false;
            displayItems = camafy$builtDisplay;
            displayItemsSearchTab = camafy$builtSearch;
            rebuildSearchTree();
            return true;
        }
        displayItems = filtered.display();
        displayItemsSearchTab = filtered.search();
        rebuildSearchTree();
        return true;
    }
}
