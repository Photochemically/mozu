package dev.expedition.bridge.mixin;

import com.simibubi.create.content.kinetics.belt.behaviour.DirectBeltInputBehaviour;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import com.simibubi.create.content.kinetics.saw.SawBlockEntity;
import com.simibubi.create.content.kinetics.crusher.CrushingWheelControllerBlockEntity;
import com.simibubi.create.content.kinetics.millstone.MillstoneBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.IItemHandler;
import dev.expedition.bridge.content.wda.Freight;
import dev.expedition.bridge.content.wda.BasinFreight;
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
        if(sim||!Freight.sawCandidate(source,source.stack))return;
        BlockEntity tile=((DirectBeltInputBehaviour)(Object)this).blockEntity;
        if(tile instanceof MillstoneBlockEntity mill){
            BasinFreight.receiving(source,mill.inputInv);expedition$delivery=source;return;
        }
        if(tile instanceof BasinFreight.Slots b){
            BasinFreight.receiving(source,b.expedition$inputs());expedition$delivery=source;return;
        }
        var inv=expedition$buffer(tile);
        if(inv==null)return;
        for(int i=0;i<inv.getSlots();i++)if(!inv.getStackInSlot(i).isEmpty())return;
        expedition$delivery=source;
    }
    @Inject(method="defaultInsertionCallback",at=@At("RETURN"),require=1)
    private void expedition$feed(TransportedItemStack source,Direction dir,boolean sim,CallbackInfoReturnable<ItemStack> ci){
        var delivery=expedition$delivery;expedition$delivery=null;
        if(sim||source!=delivery||!ci.getReturnValue().isEmpty())return;
        BlockEntity tile=((DirectBeltInputBehaviour)(Object)this).blockEntity;
        if(tile instanceof MillstoneBlockEntity mill){BasinFreight.received(source,source.stack,tile,mill.inputInv);return;}
        if(tile instanceof BasinFreight.Slots b){BasinFreight.received(source,source.stack,tile,b.expedition$inputs());return;}
        var inv=expedition$buffer(tile);if(inv==null)return;
        for(int i=1;i<inv.getSlots();i++)if(!inv.getStackInSlot(i).isEmpty())return;
        Freight.sawAccepted(source,source.stack,tile,inv.getStackInSlot(0));
    }
    @Unique private static IItemHandler expedition$buffer(BlockEntity tile){
        if(tile instanceof SawBlockEntity saw)return saw.inventory;
        if(tile instanceof CrushingWheelControllerBlockEntity crusher)return crusher.inventory;
        return null;
    }
}
