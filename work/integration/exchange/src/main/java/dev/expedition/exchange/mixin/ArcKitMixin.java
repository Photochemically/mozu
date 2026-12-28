package dev.expedition.exchange.mixin;

import dev.expedition.exchange.EnhancementSafety;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.crafting.ArcRecyclingRecipe",remap=false)
abstract class ArcKitMixin {
    // Do not suppress output after a machine has already consumed the stack.
    @Inject(method="matches(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/NonNullList;)Z",
            at=@At("RETURN"),cancellable=true,require=1,remap=false)
    private void exchange$kit(ItemStack input,NonNullList<ItemStack> additives,CallbackInfoReturnable<Boolean> cir) {
        if(cir.getReturnValue() && EnhancementSafety.protectedInput(input)) cir.setReturnValue(false);
    }
}
