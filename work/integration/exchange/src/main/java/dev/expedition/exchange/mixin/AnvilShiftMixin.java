package dev.expedition.exchange.mixin;

import dev.expedition.exchange.GearReceipt;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observe one server-side anvil result move. No changes to clicks, stacks or Forge events. */
@Mixin(value=ItemCombinerMenu.class,remap=false)
abstract class AnvilShiftMixin implements GearReceipt.ShiftMenu {
    @Unique private GearReceipt.Shift exchange$shift;
    @Override public GearReceipt.Shift exchange$currentShift(){return exchange$shift;}

    @Inject(method={"quickMoveStack","m_7648_"},at=@At("HEAD"),require=1,allow=1,remap=false)
    private void exchange$startShift(Player player,int slot,CallbackInfoReturnable<ItemStack> callback){
        exchange$shift=slot==2 && player instanceof ServerPlayer p && (Object)this instanceof AnvilMenu menu
            ?GearReceipt.beginShift(p,menu):null;
    }

    @Inject(method={"quickMoveStack","m_7648_"},at=@At("RETURN"),require=1,remap=false)
    private void exchange$finishShift(Player player,int slot,CallbackInfoReturnable<ItemStack> callback){
        var shift=exchange$shift;
        exchange$shift=null;
        if(shift!=null && slot==2 && player instanceof ServerPlayer p && (Object)this instanceof AnvilMenu menu)
            shift.finish(p,menu,callback.getReturnValue());
    }
}
