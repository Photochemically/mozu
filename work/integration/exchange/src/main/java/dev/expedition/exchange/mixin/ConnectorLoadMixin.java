package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.api.energy.MutableEnergyStorage;
import dev.expedition.exchange.FlowHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.metal.EnergyConnectorBlockEntity",remap=false)
abstract class ConnectorLoadMixin {
    @Redirect(method="tickServer",at=@At(value="INVOKE",
        target="Lblusunrize/immersiveengineering/api/energy/MutableEnergyStorage;extractEnergy(IZ)I"),
        remap=false,require=1,allow=1)
    private int exchange$bufferOutput(MutableEnergyStorage storage,int amount,boolean simulate){
        return FlowHooks.load(this,storage,amount,simulate,false);
    }
}
