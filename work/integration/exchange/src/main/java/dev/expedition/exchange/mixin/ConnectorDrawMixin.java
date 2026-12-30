package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.api.energy.MutableEnergyStorage;
import blusunrize.immersiveengineering.common.blocks.metal.EnergyConnectorBlockEntity;
import dev.expedition.exchange.FlowHooks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.metal.EnergyConnectorBlockEntity$ConnectorEnergyStorage",remap=false)
abstract class ConnectorDrawMixin {
    @Shadow @Final EnergyConnectorBlockEntity this$0;
    @Inject(method="receiveEnergy",at=@At("RETURN"),remap=false,require=4,allow=4)
    private void exchange$bufferInput(int request,boolean simulate,CallbackInfoReturnable<Integer> result){
        if(!simulate && request>0)FlowHooks.deposit(this$0,request,result.getReturnValueI());
    }

    @Redirect(method="extractEnergy",at=@At(value="INVOKE",
        target="Lblusunrize/immersiveengineering/api/energy/MutableEnergyStorage;extractEnergy(IZ)I"),
        remap=false,require=1,allow=1)
    private int exchange$bufferPull(MutableEnergyStorage storage,int amount,boolean simulate){
        return FlowHooks.load(this$0,storage,amount,simulate,true);
    }
}
