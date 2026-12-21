package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.MachineRecovery;
import dev.expedition.bridge.content.wda.TankRecovery;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets={"com.simibubi.create.content.kinetics.saw.SawBlockEntity",
        "com.simibubi.create.content.kinetics.crusher.CrushingWheelControllerBlockEntity",
        "com.simibubi.create.content.kinetics.millstone.MillstoneBlockEntity",
        "com.simibubi.create.content.processing.basin.BasinBlockEntity",
        "com.simibubi.create.content.logistics.tunnel.BrassTunnelBlockEntity"},remap=false)
public abstract class MachineRecoveryPathMixin implements dev.expedition.bridge.content.wda.BasinFreight.Machine {
    @Unique private TankRecovery expedition$pendingTank;
    @Unique private MachineRecovery expedition$pendingMachine;

    @Inject(remap=false,method="write",at=@At("RETURN"),require=1,allow=2)
    private void expedition$saveMachine(CompoundTag n,boolean packet,CallbackInfo ci){
        if(!packet){
            var tile=(BlockEntity)(Object)this;
            MachineRecovery.write(tile,n,expedition$pendingMachine);
            TankRecovery.write(tile,n,expedition$pendingTank);
        }
    }
    @Inject(remap=false,method="read",at=@At("RETURN"),require=1,allow=2)
    private void expedition$readMachine(CompoundTag n,boolean packet,CallbackInfo ci){
        if(!packet){
            var tile=(BlockEntity)(Object)this;
            expedition$pendingMachine=MachineRecovery.read(tile,n);
            expedition$pendingTank=TankRecovery.read(tile,n);
        }
    }
    @Inject(remap=false,method="tick",at=@At("HEAD"),require=1,allow=1)
    private void expedition$resumeMachine(CallbackInfo ci){
        if(expedition$pendingMachine!=null&&expedition$pendingMachine.done((BlockEntity)(Object)this))
            expedition$pendingMachine=null;
        if(expedition$pendingTank!=null&&expedition$pendingTank.done((BlockEntity)(Object)this))
            expedition$pendingTank=null;
    }
}
