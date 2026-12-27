package dev.expedition.exchange.mixin;

import dev.expedition.exchange.PartContinuity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets={"net.silentchaos512.gear.crafting.recipe.smithing.CoatingSmithingRecipe",
    "net.silentchaos512.gear.crafting.recipe.smithing.UpgradeSmithingRecipe"},remap=false)
abstract class PartUpgradeMixin {
    @Inject(method="applyUpgrade(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;",
            at=@At("RETURN"),cancellable=true,require=1,remap=false)
    private void exchange$upgrade(ItemStack gear,ItemStack ingredient,CallbackInfoReturnable<ItemStack> cir) {
        var out=cir.getReturnValue();
        if(!out.isEmpty()) cir.setReturnValue(PartContinuity.check(gear,out));
    }
}
