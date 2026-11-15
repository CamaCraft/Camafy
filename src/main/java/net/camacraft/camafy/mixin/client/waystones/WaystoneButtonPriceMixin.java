package net.camacraft.camafy.mixin.client.waystones;

import net.camacraft.camafy.client.economy.TravelQuotesClient;
import net.camacraft.camafy.economy.travel.TravelQuotes;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

/**
 * The price of a trip in Waystones' own list (0.1.107): each destination button of Waystones 14.1's
 * {@code WaystoneButton} shows what the trip costs, as the server priced it ({@link TravelQuotes}: CamaCraft Economy
 * sends the prices as the list opens), with a gold nugget and the amount where Waystones draws its experience price,
 * a tooltip with the price and the player's balance, and the button greyed out when the player can't pay. A list the
 * server priced nothing for is drawn as Waystones draws it. Plain Mixin, by name ({@code @Pseudo}), client only,
 * applied only with Waystones and not with {@code -Dcamafy.waystonesPrices=false} ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "net.blay09.mods.waystones.client.gui.widget.WaystoneButton", remap = false)
public abstract class WaystoneButtonPriceMixin {
    @Unique
    private static final ItemStack CAMAFY$COIN = new ItemStack(Items.GOLD_NUGGET);
    @Unique
    private static Method camafy$uid;
    @Unique
    private static boolean camafy$looked;

    @Unique
    private UUID camafy$destination;

    @Inject(method = "<init>", at = @At("TAIL"), remap = false, require = 0)
    private void camafy$keepDestination(int x, int y, @Coerce Object waystone, int xpLevelCost, Button.OnPress press, CallbackInfo ci) {
        camafy$destination = camafy$uidOf(waystone);
    }

    @Inject(method = {"m_87963_", "renderWidget"}, at = @At("TAIL"), remap = false, require = 0)
    private void camafy$drawPrice(GuiGraphics g, int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
        OptionalLong price = TravelQuotesClient.price(camafy$destination);
        if (price.isEmpty()) return;
        TravelQuotes.Quotes quotes = TravelQuotesClient.forOpenMenu();
        if (quotes == null) return;
        Minecraft mc = Minecraft.getInstance();
        AbstractWidget self = (AbstractWidget) (Object) this;
        long cost = price.getAsLong();
        if (cost <= 0) return;   // the waystone one stands at, or a free trip: no price to show, as Waystones shows no level for it
        boolean creative = mc.player != null && mc.player.getAbilities().instabuild;
        boolean canPay = creative || cost <= quotes.balance();
        if (!canPay) self.active = false;   // never the other way: Waystones greys out what it refuses itself
        int x = self.getX() + 2, y = self.getY() + 2;
        g.renderItem(CAMAFY$COIN, x, y);
        String amount = TravelQuotesClient.compact(cost);
        g.renderItemDecorations(mc.font, CAMAFY$COIN, x, y, (canPay ? ChatFormatting.GOLD : ChatFormatting.RED) + amount);
        if (self.isHovered() && mouseX <= self.getX() + 18) {
            String currency = quotes.currencyPlural().isEmpty() ? "coins" : quotes.currencyPlural();
            Component line = Component.literal("Travel here costs " + String.format(java.util.Locale.ROOT, "%,d", cost) + " " + currency)
                    .withStyle(canPay ? ChatFormatting.GREEN : ChatFormatting.RED);
            Component have = Component.literal("You have " + String.format(java.util.Locale.ROOT, "%,d", quotes.balance()) + " " + currency)
                    .withStyle(ChatFormatting.GRAY);
            g.renderTooltip(mc.font, List.of(line, have), Optional.empty(), mouseX, mouseY + 9);
        }
    }

    @Unique
    private static UUID camafy$uidOf(Object waystone) {
        if (waystone == null) return null;
        if (!camafy$looked) {
            camafy$looked = true;
            try {
                camafy$uid = Class.forName("net.blay09.mods.waystones.api.IWaystone").getMethod("getWaystoneUid");
            } catch (ReflectiveOperationException | LinkageError e) {
                camafy$uid = null;
            }
        }
        if (camafy$uid == null) return null;
        try {
            Object id = camafy$uid.invoke(waystone);
            return id instanceof UUID u ? u : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }
}
