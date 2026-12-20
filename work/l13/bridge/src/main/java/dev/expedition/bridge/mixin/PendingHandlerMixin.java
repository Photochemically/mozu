package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.PendingInventory;
import dev.expedition.bridge.diagnostics.WdaBuildReport.Delay;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.wrapper.InvWrapper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Return the original insertion, or no extraction, before the wrapper reads a pending slot. */
@Mixin(value=InvWrapper.class,remap=false)
abstract class PendingHandlerMixin {
    @Inject(method="insertItem",at=@At("HEAD"),cancellable=true,require=1,allow=1,remap=false)
    private void expedition$deferInsert(int slot,ItemStack stack,boolean simulate,CallbackInfoReturnable<ItemStack> cir) {
        if(PendingInventory.deferred(((InvWrapper)(Object)this).getInv(),Delay.INSERT))cir.setReturnValue(stack);
    }
    @Inject(method="extractItem",at=@At("HEAD"),cancellable=true,require=1,allow=1,remap=false)
    private void expedition$deferExtract(int slot,int amount,boolean simulate,CallbackInfoReturnable<ItemStack> cir) {
        if(PendingInventory.deferred(((InvWrapper)(Object)this).getInv(),Delay.EXTRACT))cir.setReturnValue(ItemStack.EMPTY);
    }
}
