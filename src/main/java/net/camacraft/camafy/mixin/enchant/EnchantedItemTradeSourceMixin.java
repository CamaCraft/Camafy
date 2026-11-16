package net.camacraft.camafy.mixin.enchant;

import net.camacraft.camafy.enchant.EnchantControl;
import net.camacraft.camafy.enchant.EnchantSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A villager's enchanted tool or armour offer picks as a trade (0.1.109): vanilla's {@code EnchantedItemForEmeralds}
 * enchants through the same random pick as the table, so its thread is marked {@link EnchantSource#TRADES} meanwhile.
 * Enchanted book offers pick from the registry themselves; {@code AbstractVillagerOffersEnchantMixin} holds those.
 */
@Mixin(targets = "net.minecraft.world.entity.npc.VillagerTrades$EnchantedItemForEmeralds")
public abstract class EnchantedItemTradeSourceMixin {
    @Unique
    private static final ThreadLocal<EnchantSource> camafy$before = new ThreadLocal<>();

    @Inject(method = "getOffer", at = @At("HEAD"))
    private void camafy$tradeStarts(Entity trader, RandomSource random, CallbackInfoReturnable<MerchantOffer> cir) {
        camafy$before.set(EnchantControl.enter(EnchantSource.TRADES));
    }

    @Inject(method = "getOffer", at = @At("RETURN"))
    private void camafy$tradeEnds(Entity trader, RandomSource random, CallbackInfoReturnable<MerchantOffer> cir) {
        EnchantControl.leave(camafy$before.get());
        camafy$before.remove();
    }
}
