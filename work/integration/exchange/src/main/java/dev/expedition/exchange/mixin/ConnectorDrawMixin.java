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

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.metal.EnergyConnectorBlockEntity$ConnectorEnergyStorage",remap=false)
abstract class ConnectorDrawMixin {
    @Shadow @Final EnergyConnectorBlockEntity this$0;
    @Redirect(method="extractEnergy",at=@At(value="INVOKE",
        target="Lblusunrize/immersiveengineering/api/energy/MutableEnergyStorage;extractEnergy(IZ)I"),
        remap=false,require=1,allow=1)
    private int exchange$bufferPull(MutableEnergyStorage storage,int amount,boolean simulate){
        return FlowHooks.load(this$0,storage,amount,simulate,true);
    }
}
