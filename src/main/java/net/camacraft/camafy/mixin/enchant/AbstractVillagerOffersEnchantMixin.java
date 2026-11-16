package net.camacraft.camafy.mixin.enchant;

import net.camacraft.camafy.enchant.EnchantControl;
import net.camacraft.camafy.enchant.EnchantSource;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Trades follow the enchantment rules (0.1.109). Vanilla's {@code AbstractVillager.addOffersFromItemListings}, where a
 * villager's new level and a wandering trader's stock are drawn, is followed at its return: of the offers it just
 * added, one whose result carries an enchantment trades may not give (or a disabled one) is drawn again from the same
 * listings (a librarian's enchanted book picks another enchantment), and an enchantment above its cap is lowered in
 * place. Offers a villager already had are left alone. Beside the item bans' injection at the same return; both stack.
 */
@Mixin(AbstractVillager.class)
public abstract class AbstractVillagerOffersEnchantMixin {
    @Unique
    private static final ThreadLocal<Integer> camafy$sizeBefore = new ThreadLocal<>();
    @Unique
    private static final int camafy$DRAWS = 8;

    @Inject(method = "addOffersFromItemListings", at = @At("HEAD"))
    private void camafy$countBefore(MerchantOffers offers, VillagerTrades.ItemListing[] listings, int max, CallbackInfo ci) {
        camafy$sizeBefore.set(offers == null ? 0 : offers.size());
    }

    @Inject(method = "addOffersFromItemListings", at = @At("RETURN"))
    private void camafy$enchantRules(MerchantOffers offers, VillagerTrades.ItemListing[] listings, int max, CallbackInfo ci) {
        Integer before = camafy$sizeBefore.get();
        camafy$sizeBefore.remove();
        if (offers == null || offers.isEmpty() || listings == null || !EnchantControl.active()) return;
        AbstractVillager self = (AbstractVillager) (Object) this;
        if (self.level().isClientSide()) return;
        int start = before == null ? 0 : Math.min(before, offers.size());
        int redraw = 0;
        for (int i = offers.size() - 1; i >= start; i--) {
            MerchantOffer offer = offers.get(i);
            if (camafy$shutOut(offer.getResult())) {
                offers.remove(i);
                redraw++;
            } else {
                camafy$lowerToCaps(offer.getResult());
            }
        }
        if (redraw == 0) return;
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < listings.length; i++) order.add(i);
        for (int attempt = 0; attempt < camafy$DRAWS && redraw > 0; attempt++) {
            Collections.shuffle(order, new java.util.Random(self.getRandom().nextLong()));
            for (int i : order) {
                if (redraw <= 0) break;
                VillagerTrades.ItemListing listing = listings[i];
                MerchantOffer offer = listing == null ? null : listing.getOffer(self, self.getRandom());
                if (offer == null || camafy$shutOut(offer.getResult())) continue;
                camafy$lowerToCaps(offer.getResult());
                if (camafy$alreadyOffered(offers, offer.getResult())) continue; // never the same offer twice
                offers.add(offer);
                redraw--;
            }
        }
    }

    @Unique
    private static boolean camafy$shutOut(ItemStack result) {
        if (result.isEmpty() || !(result.isEnchanted() || result.is(Items.ENCHANTED_BOOK))) return false;
        for (Enchantment e : EnchantmentHelper.getEnchantments(result).keySet()) {
            if (!EnchantControl.allowed(e, EnchantSource.TRADES)) return true;
        }
        return false;
    }

    @Unique
    private static boolean camafy$alreadyOffered(MerchantOffers offers, ItemStack result) {
        for (MerchantOffer o : offers) if (ItemStack.isSameItemSameTags(o.getResult(), result)) return true;
        return false;
    }

    @Unique
    private static void camafy$lowerToCaps(ItemStack result) {
        if (result.isEmpty() || !(result.isEnchanted() || result.is(Items.ENCHANTED_BOOK))) return;
        Map<Enchantment, Integer> map = EnchantmentHelper.getEnchantments(result);
        boolean changed = false;
        for (Map.Entry<Enchantment, Integer> e : map.entrySet()) {
            int cap = EnchantControl.cap(e.getKey());
            if (e.getValue() > cap) {
                e.setValue(cap);
                changed = true;
            }
        }
        if (changed) net.camacraft.camafy.enchant.EnchantSanitizer.write(map, result); // an offer's result is changed where it is
    }
}
