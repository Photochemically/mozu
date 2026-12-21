package dev.expedition.bridge.mixin;

import com.simibubi.create.content.kinetics.belt.behaviour.DirectBeltInputBehaviour;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import com.simibubi.create.content.kinetics.saw.SawBlockEntity;
import dev.expedition.bridge.content.wda.Freight;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="com.simibubi.create.content.kinetics.belt.behaviour.DirectBeltInputBehaviour",remap=false)
public abstract class SawFeedPathMixin {
    @Unique private TransportedItemStack expedition$delivery;
    @Inject(method="defaultInsertionCallback",at=@At("HEAD"),require=1,allow=1)
    private void expedition$emptySaw(TransportedItemStack source,Direction dir,boolean sim,CallbackInfoReturnable<ItemStack> ci){
        expedition$delivery=null;
        if(!sim && ((DirectBeltInputBehaviour)(Object)this).blockEntity instanceof SawBlockEntity saw
                && Freight.sawCandidate(source,source.stack) && saw.inventory.isEmpty())expedition$delivery=source;
    }
    @Inject(method="defaultInsertionCallback",at=@At("RETURN"),require=1)
    private void expedition$feed(TransportedItemStack source,Direction dir,boolean sim,CallbackInfoReturnable<ItemStack> ci){
        var delivery=expedition$delivery;expedition$delivery=null;
        if(sim||source!=delivery||!ci.getReturnValue().isEmpty()
                ||!(((DirectBeltInputBehaviour)(Object)this).blockEntity instanceof SawBlockEntity saw))return;
        for(int i=1;i<saw.inventory.getSlots();i++)if(!saw.inventory.getStackInSlot(i).isEmpty())return;
        Freight.sawAccepted(source,source.stack,saw,saw.inventory.getStackInSlot(0));
    }
}
