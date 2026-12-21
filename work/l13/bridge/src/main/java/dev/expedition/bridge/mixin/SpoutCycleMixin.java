package dev.expedition.bridge.mixin;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import dev.expedition.bridge.content.wda.LiquidLinks;
import com.simibubi.create.foundation.blockEntity.behaviour.fluid.SmartFluidTankBehaviour;
import net.minecraft.world.level.block.entity.BlockEntity;
import com.simibubi.create.content.fluids.spout.FillingBySpout;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

@Pseudo
@Mixin(targets="com.simibubi.create.content.fluids.spout.SpoutBlockEntity",remap=false)
public abstract class SpoutCycleMixin {
    @Shadow SmartFluidTankBehaviour tank;
    @Unique private LiquidLinks.Fill expedition$fill;

    @Redirect(method="whenItemHeld",at=@At(value="INVOKE",target="Lcom/simibubi/create/content/fluids/spout/FillingBySpout;fillItem(Lnet/minecraft/world/level/Level;ILnet/minecraft/world/item/ItemStack;Lnet/minecraftforge/fluids/FluidStack;)Lnet/minecraft/world/item/ItemStack;"),require=1,allow=1)
    private ItemStack expedition$fillCycle(Level level,int used,ItemStack input,FluidStack fluid){
        var f=LiquidLinks.Fill.before((BlockEntity)(Object)this,tank,used,input,fluid);
        var result=FillingBySpout.fillItem(level,used,input,fluid);
        if(f!=null)f.produced(result);
        expedition$fill=f;
        return result;
    }
    @Inject(method="whenItemHeld",at=@At("TAIL"),require=1,allow=1)
    private void expedition$endFill(CallbackInfoReturnable<?> ci){
        var f=expedition$fill;expedition$fill=null;
        if(f!=null)f.finish((BlockEntity)(Object)this,tank);
    }
}
