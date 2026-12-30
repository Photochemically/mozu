package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.api.wires.localhandlers.EnergyTransferHandler.EnergyConnector;
import dev.expedition.exchange.FlowHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.api.wires.localhandlers.EnergyTransferHandler",remap=false)
abstract class WireFlowMixin {
    @Redirect(method="transferPower",at=@At(value="INVOKE",
        target="Lit/unimi/dsi/fastutil/objects/Object2DoubleOpenHashMap;addTo(Ljava/lang/Object;D)D"),
        remap=false,require=1,allow=1)
    private double exchange$pathLoad(it.unimi.dsi.fastutil.objects.Object2DoubleOpenHashMap<Object> map,
                                     Object cable,double amount){
        return FlowHooks.segment(this,map,cable,amount);
    }
    @Redirect(method="transferPower",at=@At(value="INVOKE",
        target="Lblusunrize/immersiveengineering/api/wires/localhandlers/EnergyTransferHandler$EnergyConnector;getAvailableEnergy()I"),
        remap=false,require=1,allow=1)
    private int exchange$feedPoint(EnergyConnector port){return FlowHooks.available(this,port);}
    @Redirect(method="transferPower",at=@At(value="INVOKE",
        target="Lblusunrize/immersiveengineering/api/wires/localhandlers/EnergyTransferHandler$EnergyConnector;insertEnergy(I)V"),
        remap=false,require=1,allow=1)
    private void exchange$wireIn(EnergyConnector port,int amount){FlowHooks.transfer(this,port,amount,true);}
    @Redirect(method="transferPower",at=@At(value="INVOKE",
        target="Lblusunrize/immersiveengineering/api/wires/localhandlers/EnergyTransferHandler$EnergyConnector;extractEnergy(I)V"),
        remap=false,require=2,allow=2)
    private void exchange$wireOut(EnergyConnector port,int amount){FlowHooks.transfer(this,port,amount,false);}
}
