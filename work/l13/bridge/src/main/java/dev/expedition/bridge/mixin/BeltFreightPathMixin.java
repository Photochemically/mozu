package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.Freight;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.item.ItemStack;
import java.util.List;
import java.util.Iterator;
import java.util.function.Function;
import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour.TransportedResult;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import net.minecraft.world.entity.item.ItemEntity;

@Pseudo
@Mixin(targets="com.simibubi.create.content.kinetics.belt.transport.BeltInventory",remap=false)
public abstract class BeltFreightPathMixin implements dev.expedition.bridge.content.wda.BeltRecovery.Waiting {
    public List<TransportedItemStack> expedition$awaiting(){return toInsert;}
    @Shadow @Final private List<TransportedItemStack> toInsert;
    @Shadow @Final private List<TransportedItemStack> toRemove;
    @Shadow private TransportedItemStack lazyClientItem;

    @Inject(method="tick",at=@At(value="INVOKE",target="Ljava/util/Iterator;remove()V",
            ordinal=2,shift=At.Shift.AFTER),require=1,allow=1)
    private void expedition$removedSource(CallbackInfo ci){
        if(lazyClientItem!=null)Freight.switched(lazyClientItem,lazyClientItem.stack);
    }

    @Inject(method="applyToEachWithin",at=@At(value="INVOKE",target="Ljava/util/List;add(Ljava/lang/Object;)Z",
            ordinal=1,shift=At.Shift.AFTER),locals=LocalCapture.CAPTURE_FAILHARD,require=1,allow=1)
    private void expedition$processed(float pos,float radius,Function<?,?> process,CallbackInfo ci,
            boolean dirty,Iterator<?> it,TransportedItemStack old,ItemStack before,TransportedResult result){
        if(!Freight.watching(old))return;
        var outputs=result.getOutputs();
        if(!result.hasHeldOutput() && (outputs.size()!=1 || outputs.get(0).stack.getCount()!=before.getCount())){
            boolean queued=!toRemove.isEmpty() && toRemove.get(toRemove.size()-1)==old
                    && !outputs.isEmpty() && outputs.size()<=16 && toInsert.size()>=outputs.size();
            for(int i=0;queued && i<outputs.size();i++)
                queued=toInsert.get(toInsert.size()-outputs.size()+i)==outputs.get(i);
            Freight.yielded(old,old.stack,before,queued?outputs:List.of(),
                    queued?outputs.stream().map(o->o.stack).toList():List.of());
            return;
        }
        var out=outputs.size()==1?outputs.get(0):null;
        var held=result.hasHeldOutput()?result.getHeldOutput():null;
        int last=toInsert.size()-1;
        boolean queued=out!=null && last>=0 && toInsert.get(last)==out && !toRemove.isEmpty()
                && toRemove.get(toRemove.size()-1)==old && (held==null || last>0 && toInsert.get(last-1)==held);
        Freight.processed(old,old.stack,before,out,out==null?ItemStack.EMPTY:out.stack,
                held,held==null?ItemStack.EMPTY:held.stack,queued);
    }
    @Inject(method="addItem",at=@At("RETURN"),require=1,allow=1)
    private void expedition$queued(TransportedItemStack token,CallbackInfo ci){
        Freight.queued(token,token.stack,toInsert);
    }
    @ModifyVariable(method="eject",at=@At("STORE"),index=6,require=1,allow=1)
    private ItemEntity expedition$prepareEjection(ItemEntity item,TransportedItemStack token){
        Freight.preparing(token,item);return item;
    }
    @Inject(method="eject",at=@At("RETURN"),require=1,allow=1)
    private void expedition$ejected(TransportedItemStack token,CallbackInfo ci){
        Freight.ejected(token,token.stack);
    }
}
