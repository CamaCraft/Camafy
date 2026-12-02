package net.camacraft.camafy.mixin.bans;

import net.camacraft.camafy.bans.BanKind;
import net.camacraft.camafy.bans.ItemBans;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The {@code recipe} kind of an item ban covers trades too (0.1.107): a villager or a wandering trader no longer offers
 * an item whose recipes are banned. A trade is another way to make an item out of other items, and a mod's trades are
 * added by code (Point Blank's arms dealer sells every gun of the mod for emeralds, from a job block players craft), so
 * no data pack reaches them. Vanilla's {@code AbstractVillager.addOffersFromItemListings}, the one place both a
 * villager's new level and a wandering trader's stock are drawn from their listings, is followed at its return: the
 * offers it just added whose result is banned are taken out, and as many others are drawn from the same listings in
 * their place where there are some (a level is not left emptier than it needs to be). Offers a villager already has
 * are left alone. Plain Mixin, an {@code @Inject} at the return (stacks with other mods' injections).
 */
@Mixin(AbstractVillager.class)
public abstract class AbstractVillagerOffersBansMixin {

    @Inject(method = "addOffersFromItemListings", at = @At("RETURN"))
    private void camafy$noBannedTrades(MerchantOffers offers, VillagerTrades.ItemListing[] listings, int max, CallbackInfo ci) {
        // the recipe kind closes the trades as it always did; the trade kind (0.1.141) closes them and leaves the recipes
        if (offers == null || offers.isEmpty() || listings == null || !ItemBans.enabled()
                || (!ItemBans.current().has(BanKind.RECIPE) && !ItemBans.current().has(BanKind.TRADE))) return;
        AbstractVillager self = (AbstractVillager) (Object) this;
        if (self.level().isClientSide()) return;
        int removed = 0;
        for (int i = offers.size() - 1; i >= 0; i--) {
            if (camafy$banned(offers.get(i))) {
                offers.remove(i);
                removed++;
            }
        }
        if (removed == 0) return;
        // others in their place, drawn from the same listings: never a banned one, never an item already offered
        Set<Item> offered = new HashSet<>();
        for (MerchantOffer o : offers) offered.add(o.getResult().getItem());
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < listings.length; i++) order.add(i);
        Collections.shuffle(order, new java.util.Random(self.getRandom().nextLong()));
        for (int i : order) {
            if (removed <= 0) break;
            VillagerTrades.ItemListing listing = listings[i];
            MerchantOffer offer = listing == null ? null : listing.getOffer(self, self.getRandom());
            if (offer == null || camafy$banned(offer) || !offered.add(offer.getResult().getItem())) continue;
            offers.add(offer);
            removed--;
        }
    }

    private static boolean camafy$banned(MerchantOffer offer) {
        ItemStack result = offer == null ? ItemStack.EMPTY : offer.getResult();
        return !result.isEmpty() && (ItemBans.current().isBanned(result, BanKind.RECIPE) || ItemBans.current().isBanned(result, BanKind.TRADE));
    }
}
