package dev.expedition.bridge.mixin;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import dev.expedition.bridge.content.wda.LiquidLinks;
import com.simibubi.create.foundation.blockEntity.behaviour.fluid.SmartFluidTankBehaviour;
import net.minecraft.world.level.block.entity.BlockEntity;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;

@Pseudo
@Mixin(targets="com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity",remap=false)
public abstract class DrainCycleMixin {
    @Shadow SmartFluidTankBehaviour internalTank;
    @Shadow TransportedItemStack heldItem;
    @Unique private LiquidLinks.Empty expedition$empty;

    @Inject(method="continueProcessing",at=@At(value="INVOKE",target="Lcom/simibubi/create/content/fluids/transfer/GenericItemEmptying;emptyItem(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Z)Lnet/createmod/catnip/data/Pair;",ordinal=1),require=1,allow=1)
    private void expedition$beginEmpty(CallbackInfoReturnable<Boolean> ci){
        expedition$empty=LiquidLinks.Empty.before((BlockEntity)(Object)this,internalTank,heldItem==null?null:heldItem.stack);
    }
    @Inject(method="continueProcessing",at=@At("TAIL"),require=1,allow=1)
    private void expedition$endEmpty(CallbackInfoReturnable<Boolean> ci){
        var e=expedition$empty;expedition$empty=null;
        if(e!=null)e.finish((BlockEntity)(Object)this,internalTank,heldItem==null?null:heldItem.stack);
    }
}
