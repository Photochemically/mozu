package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.MillFreight;
import net.minecraftforge.items.ItemStackHandler;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets="com.simibubi.create.content.kinetics.millstone.MillstoneBlockEntity",remap=false)
public abstract class MillCyclePathMixin {
    @Shadow public ItemStackHandler inputInv;
    @Shadow public ItemStackHandler outputInv;
    @Unique private MillFreight.Cycle expedition$cycle;
    @Inject(method="process",at=@At("HEAD"),require=1,allow=1)
    private void expedition$beforeGrind(CallbackInfo ci){
        expedition$cycle=MillFreight.cycle(inputInv,outputInv);
    }
    @Inject(method="process",at=@At("TAIL"),require=1,allow=1)
    private void expedition$afterGrind(CallbackInfo ci){
        var cycle=expedition$cycle;expedition$cycle=null;
        if(cycle!=null)cycle.finish(inputInv,outputInv);
    }
}
