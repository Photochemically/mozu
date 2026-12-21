package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.BasinWater;
import net.minecraft.world.level.Level;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidHandler.FluidAction;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Do not call a handler twice. Keep the exact input and return values,
 * including simulation and partial acceptances of unrelated destinations. */
@Pseudo
@Mixin(targets="com.simibubi.create.content.fluids.FluidNetwork",remap=false)
public abstract class PumpSupplyPathMixin {
    @Shadow Level world;
    @Unique private BasinWater.Pump expedition$supply;

    @Inject(method="tick",at=@At("HEAD"),require=1,allow=1)
    private void expedition$startPump(CallbackInfo ci){expedition$supply=null;}

    @Redirect(method="tick",at=@At(value="INVOKE",target="Lnet/minecraftforge/fluids/capability/IFluidHandler;drain(Lnet/minecraftforge/fluids/FluidStack;Lnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/minecraftforge/fluids/FluidStack;"),require=1,allow=1)
    private FluidStack expedition$drainKind(IFluidHandler from,FluidStack wanted,FluidAction action){
        var actual=from.drain(wanted,action);
        expedition$supply=BasinWater.Pump.drained(world,actual,action);
        return actual;
    }
    @Redirect(method="tick",at=@At(value="INVOKE",target="Lnet/minecraftforge/fluids/capability/IFluidHandler;drain(ILnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/minecraftforge/fluids/FluidStack;"),require=1,allow=1)
    private FluidStack expedition$drainAmount(IFluidHandler from,int wanted,FluidAction action){
        var actual=from.drain(wanted,action);
        expedition$supply=BasinWater.Pump.drained(world,actual,action);
        return actual;
    }
    @Redirect(method="tick",at=@At(value="INVOKE",target="Lnet/minecraftforge/fluids/capability/IFluidHandler;fill(Lnet/minecraftforge/fluids/FluidStack;Lnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)I"),require=1,allow=1)
    private int expedition$fillTarget(IFluidHandler to,FluidStack offered,FluidAction action){
        var pump=action.execute()?expedition$supply:null;
        var before=pump==null?null:pump.before(to,offered);
        int taken=to.fill(offered,action);
        if(pump!=null)pump.after(before,taken);
        return taken;
    }
}
