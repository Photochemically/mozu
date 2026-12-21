package dev.expedition.bridge.mixin;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import dev.expedition.bridge.content.wda.OvenWitness;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.multiblocks.logic.CokeOvenLogic",remap=false)
public abstract class CokeCycleMixin {
    @Unique private OvenWitness expedition$witness;

    @Inject(method="tickServer",at=@At(value="INVOKE",target="Lblusunrize/immersiveengineering/common/util/inventory/SlotwiseItemHandler;getStackInSlot(I)Lnet/minecraft/world/item/ItemStack;",ordinal=1),require=1,allow=1)
    private void expedition$coal(@Coerce Object ctx,CallbackInfo ci){
        expedition$witness=OvenWitness.before(ctx,false);
    }
    @Inject(method="tickServer",at=@At(value="INVOKE",target="Lnet/minecraftforge/fluids/capability/templates/FluidTank;fill(Lnet/minecraftforge/fluids/FluidStack;Lnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)I",shift=At.Shift.AFTER),require=1,allow=1)
    private void expedition$coked(@Coerce Object ctx,CallbackInfo ci){
        var w=expedition$witness;expedition$witness=null;
        if(w!=null)w.finish(ctx);
    }
    @Inject(method="tickServer",at=@At(value="INVOKE",target="Lblusunrize/immersiveengineering/api/fluid/FluidUtils;fillFluidContainer(Lnet/minecraftforge/fluids/capability/IFluidHandler;IILnet/minecraftforge/items/IItemHandlerModifiable;)Z"),require=1,allow=1)
    private void expedition$canStart(@Coerce Object ctx,CallbackInfo ci){
        expedition$witness=OvenWitness.before(ctx,true);
    }
    @Inject(method="tickServer",at=@At(value="INVOKE",target="Lblusunrize/immersiveengineering/api/fluid/FluidUtils;fillFluidContainer(Lnet/minecraftforge/fluids/capability/IFluidHandler;IILnet/minecraftforge/items/IItemHandlerModifiable;)Z",shift=At.Shift.AFTER),require=1,allow=1)
    private void expedition$canEnd(@Coerce Object ctx,CallbackInfo ci){
        var w=expedition$witness;expedition$witness=null;
        if(w!=null)w.finish(ctx);
    }
}
