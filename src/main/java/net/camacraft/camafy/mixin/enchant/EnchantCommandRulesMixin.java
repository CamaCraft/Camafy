package net.camacraft.camafy.mixin.enchant;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.camacraft.camafy.enchant.EnchantControl;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.commands.EnchantCommand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;

/**
 * {@code /enchant} follows the enchantment rules (0.1.109): a disabled enchantment is refused, and a level above a
 * rule's cap fails as vanilla's own level check does. A HEAD injection that only throws.
 */
@Mixin(EnchantCommand.class)
public abstract class EnchantCommandRulesMixin {
    @Inject(method = "enchant", at = @At("HEAD"))
    private static void camafy$rules(CommandSourceStack source, Collection<? extends Entity> targets, Holder<Enchantment> holder, int level,
                                     CallbackInfoReturnable<Integer> cir) throws CommandSyntaxException {
        Enchantment e = holder.value();
        if (!EnchantControl.active()) return;
        if (EnchantControl.disabled(e)) {
            throw new SimpleCommandExceptionType(Component.literal("That enchantment is disabled on this server (config/camafy-enchantments.json).")).create();
        }
        int cap = EnchantControl.cap(e);
        if (level > cap) {
            throw new SimpleCommandExceptionType(Component.literal(level + " is higher than the maximum level of " + cap + " this server allows for that enchantment.")).create();
        }
    }
}
