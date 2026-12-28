package dev.expedition.exchange.mixin;

import dev.expedition.exchange.Dismantling;
import dev.shadowsoffire.apotheosis.adventure.affix.salvaging.SalvagingMenu;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="dev.shadowsoffire.apotheosis.adventure.affix.salvaging.SalvagingTableTile$SalvagingItemHandler",remap=false)
abstract class SalvageAutomationMixin {
    // Input slot zero has a one-item limit. Callers may still offer an entire stack.
    @Inject(method="insertItem",at=@At("HEAD"),cancellable=true,require=1,remap=false)
    private void exchange$single(int slot,ItemStack offered,boolean simulate,CallbackInfoReturnable<ItemStack> cir) {
        if(slot!=0 || offered.getCount()<=1) return;
        ItemStack one=offered.copy();
        one.setCount(1);
        var handler=(IItemHandler)(Object)this;
        boolean accepted=handler.insertItem(slot,one,simulate).isEmpty();
        var remainder=offered.copy();
        remainder.setCount(Dismantling.remaining(offered.getCount(),accepted));
        cir.setReturnValue(remainder);
    }

    // Re-enter with simulate=true for the maximum-space check. A full output never rolls.
    // Both calls use the native match and output functions, including durability and datapacks.
    @Redirect(method="insertItem",at=@At(value="INVOKE",
            target="Ldev/shadowsoffire/apotheosis/adventure/affix/salvaging/SalvagingMenu;getBestPossibleSalvageResults(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;)Ljava/util/List;",
            remap=false),require=1,allow=1,remap=false)
    private List<ItemStack> exchange$roll(Level level,ItemStack input,int slot,ItemStack offered,boolean simulate) {
        IItemHandler handler=(IItemHandler)(Object)this;
        return Dismantling.outputs(simulate,()->SalvagingMenu.getBestPossibleSalvageResults(level,input),
            ()->handler.insertItem(slot,offered,true).isEmpty(),()->SalvagingMenu.salvageItem(level,input));
    }
}
