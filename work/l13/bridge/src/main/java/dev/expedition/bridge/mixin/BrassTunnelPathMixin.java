package dev.expedition.bridge.mixin;

import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import com.simibubi.create.content.logistics.tunnel.BrassTunnelBlockEntity;
import dev.expedition.bridge.content.wda.FreightMachines;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import java.util.List;

@Pseudo
@Mixin(targets="com.simibubi.create.content.logistics.tunnel.BrassTunnelBlockEntity",remap=false)
public abstract class BrassTunnelPathMixin implements dev.expedition.bridge.content.wda.MachineRecovery.Tunnel {
    @Override public ItemStack expedition$bufferedStack(){return getStackToDistribute();}
    @Shadow public abstract ItemStack getStackToDistribute();

    @Inject(method="setStackToDistribute",at=@At("TAIL"),require=1,allow=1)
    private void expedition$loaded(ItemStack stack,Direction dir,CallbackInfo ci){
        FreightMachines.loaded((BlockEntity)(Object)this,stack);
    }
    @Inject(method="distribute",at=@At("HEAD"),require=1,allow=1)
    private void expedition$startSplit(List<?> targets,CallbackInfo ci){
        var tunnel=(BlockEntity)(Object)this;
        Object old=FreightMachines.previous(tunnel);
        FreightMachines.start(tunnel,getStackToDistribute(),old==null||old instanceof TransportedItemStack t&&t.stack.isEmpty());
    }
    @Inject(method="insertIntoTunnel",at=@At("HEAD"),require=1,allow=1)
    private void expedition$offer(BrassTunnelBlockEntity target,Direction dir,ItemStack stack,boolean sim,CallbackInfoReturnable<ItemStack> ci){
        if(!sim)FreightMachines.sending((BlockEntity)(Object)this,stack);
    }
    @ModifyVariable(method="insertIntoTunnel",at=@At("STORE"),index=16,require=1,allow=1)
    private ItemEntity expedition$air(ItemEntity e){
        FreightMachines.flying((BlockEntity)(Object)this,e);return e;
    }
    @Inject(method="insertIntoTunnel",at=@At("RETURN"),require=1)
    private void expedition$remainder(BrassTunnelBlockEntity target,Direction dir,ItemStack stack,boolean sim,CallbackInfoReturnable<ItemStack> ci){
        if(!sim)FreightMachines.returned((BlockEntity)(Object)this,stack,ci.getReturnValue());
    }
    @Inject(method="distribute",at=@At("RETURN"),require=1)
    private void expedition$endSplit(List<?> targets,CallbackInfo ci){
        FreightMachines.finish((BlockEntity)(Object)this,getStackToDistribute());
    }
}
