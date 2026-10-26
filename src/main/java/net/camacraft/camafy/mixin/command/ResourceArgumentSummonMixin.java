package net.camacraft.camafy.mixin.command;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.camacraft.camafy.command.SummonMultiples;
import net.minecraft.commands.arguments.ResourceArgument;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Lets {@code /summon}'s entity argument be a list ({@link SummonMultiples}: {@code pig*12}, {@code zombie,spider*5}).
 * Vanilla's {@code ResourceArgument#parse} reads one resource location and resolves it; neither {@code *} nor {@code ,}
 * can be part of one, so when the argument is for the entity-type registry, the feature is on and the reader stands on
 * one of them after the id, the rest of the list is read and checked here (every id against the argument's own lookup,
 * every count, the limit) and the parse ends after the list, where Brigadier would have failed on the {@code *}. Every
 * other argument and every plain {@code /summon} are untouched. Plain Mixin, both sides: on a client with Camafy the typed
 * list parses too (no red text) while the argument's suggestions stay vanilla's. Since 0.1.53.
 */
@Mixin(ResourceArgument.class)
public abstract class ResourceArgumentSummonMixin<T> {
    @Shadow @Final ResourceKey<? extends Registry<T>> registryKey;
    @Shadow @Final private HolderLookup<T> registryLookup;

    @Inject(method = "parse(Lcom/mojang/brigadier/StringReader;)Lnet/minecraft/core/Holder$Reference;", at = @At("RETURN"))
    private void camafy$summonList(StringReader reader, CallbackInfoReturnable<Holder.Reference<T>> cir) throws CommandSyntaxException {
        if (!reader.canRead()) return;
        char next = reader.peek();
        if (next != '*' && next != ',') return;
        if (!Registries.ENTITY_TYPE.equals(this.registryKey) || !SummonMultiples.enabled()) return;
        @SuppressWarnings("unchecked")
        HolderLookup<EntityType<?>> lookup = (HolderLookup<EntityType<?>>) (HolderLookup<?>) this.registryLookup;
        @SuppressWarnings("unchecked")
        Holder.Reference<EntityType<?>> first = (Holder.Reference<EntityType<?>>) (Holder.Reference<?>) cir.getReturnValue();
        SummonMultiples.readRest(reader, first, lookup);
    }
}
