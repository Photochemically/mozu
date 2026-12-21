package dev.expedition.bridge.mixin;

import com.simibubi.create.content.processing.basin.*;
import dev.expedition.bridge.content.wda.BasinFreight;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import com.simibubi.create.foundation.item.SmartInventory;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.fluids.FluidStack;
import java.util.List;

@Pseudo
@Mixin(targets="com.simibubi.create.content.processing.basin.BasinBlockEntity",remap=false)
public abstract class BasinBufferPathMixin implements BasinFreight.Slots {
    @Shadow public BasinInventory inputInventory;
    @Shadow protected SmartInventory outputInventory;
    @Shadow protected List<ItemStack> spoutputBuffer;
    @Shadow protected net.minecraftforge.common.util.LazyOptional<net.minecraftforge.items.IItemHandlerModifiable> itemCapability;
    @Shadow protected net.minecraftforge.common.util.LazyOptional<net.minecraftforge.fluids.capability.IFluidHandler> fluidCapability;
    public net.minecraftforge.fluids.capability.IFluidHandler expedition$fluids(){return fluidCapability.orElse(null);}
    public boolean expedition$handles(IItemHandler candidate){
        return candidate!=null&&itemCapability.orElse(null)==candidate;
    }
    public net.minecraft.core.BlockPos expedition$sideTarget(){
        var tile=(BlockEntity)(Object)this;
        var direction=tile.getBlockState().getValue(BasinBlock.FACING);
        return direction==net.minecraft.core.Direction.DOWN?null:tile.getBlockPos().below().relative(direction);
    }
    public List<ItemStack> expedition$overflow(){return spoutputBuffer;}
    // The actual item capability selected by Create, before any simulated or real inserts.
    @ModifyVariable(method="tryClearingSpoutputOverflow",at=@At("STORE"),index=6,require=1,allow=1)
    private IItemHandler expedition$beforeSpout(IItemHandler target){
        BasinFreight.sending((BlockEntity)(Object)this,target);return target;
    }
    @Inject(method="tryClearingSpoutputOverflow",at=@At("TAIL"),require=1,allow=1)
    private void expedition$afterSpout(CallbackInfo ci){BasinFreight.sent((BlockEntity)(Object)this);}
    public IItemHandler expedition$inputs(){return inputInventory;}
    public IItemHandler expedition$outputs(){return outputInventory;}

    @Inject(method="acceptOutputs",at=@At("RETURN"),require=1,allow=1)
    private void expedition$acceptedOutputs(List<ItemStack> items,List<FluidStack> fluids,boolean simulation,CallbackInfoReturnable<Boolean> ci){
        if(!simulation)BasinFreight.accepted((BlockEntity)(Object)this,items,!fluids.isEmpty(),ci.getReturnValueZ());
    }
}
