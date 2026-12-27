package dev.expedition.exchange.mixin;

import dev.expedition.exchange.PartContinuity;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets={"net.silentchaos512.gear.crafting.recipe.GearPartSwapRecipe",
    "net.silentchaos512.gear.crafting.recipe.ModKitRemovePartRecipe"},remap=false)
abstract class PartSwapMixin {
    @Inject(method="assemble(Lnet/minecraft/world/inventory/CraftingContainer;Lnet/minecraft/core/RegistryAccess;)Lnet/minecraft/world/item/ItemStack;",
            at=@At("RETURN"),cancellable=true,require=1,remap=false)
    private void exchange$swap(CraftingContainer grid,RegistryAccess registry,CallbackInfoReturnable<ItemStack> cir) {
        var out=cir.getReturnValue();
        if(!out.isEmpty()) cir.setReturnValue(PartContinuity.fromGrid(grid,out));
    }
}
