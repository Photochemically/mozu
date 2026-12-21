package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.Freight;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraftforge.items.IItemHandler;
import org.apache.commons.lang3.tuple.Pair;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=net.minecraftforge.items.VanillaInventoryCodeHooks.class,remap=false)
public abstract class HopperRelayPathMixin {
    @Inject(method="lambda$extractHook$0",at=@At("HEAD"),require=1,allow=1)
    private static void expedition$beforePull(net.minecraft.world.level.block.entity.Hopper hopper,Pair<?,?> pair,CallbackInfoReturnable<Boolean> ci){
        dev.expedition.bridge.content.wda.BasinFreight.pulling(hopper,pair);
    }
    @Inject(method="lambda$extractHook$0",at=@At("RETURN"),require=1)
    private static void expedition$afterPull(net.minecraft.world.level.block.entity.Hopper hopper,Pair<?,?> pair,CallbackInfoReturnable<Boolean> ci){
        dev.expedition.bridge.content.wda.BasinFreight.pulled(hopper,pair,Boolean.TRUE.equals(ci.getReturnValue()));
    }

    @Inject(method="lambda$insertHook$2",at=@At("HEAD"),require=1,allow=1)
    private static void expedition$beforeDispatch(HopperBlockEntity hopper,Pair<?,?> pair,CallbackInfoReturnable<Boolean> ci){
        Freight.pushing(hopper);
    }
    @Inject(method="putStackInInventoryAllSlots",at=@At("HEAD"),require=1,allow=1)
    private static void expedition$bindDispatch(BlockEntity from,Object dest,IItemHandler handler,ItemStack unit,CallbackInfoReturnable<ItemStack> ci){
        Freight.sending(from,handler,unit);
    }
    @Inject(method="lambda$insertHook$2",at=@At("RETURN"),require=1)
    private static void expedition$afterDispatch(HopperBlockEntity hopper,Pair<?,?> pair,CallbackInfoReturnable<Boolean> ci){
        Freight.pushed(hopper,Boolean.TRUE.equals(ci.getReturnValue()));
    }
}
