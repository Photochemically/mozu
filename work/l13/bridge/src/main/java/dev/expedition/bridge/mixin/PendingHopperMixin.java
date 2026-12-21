package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.WdaBuildQueue;
import dev.expedition.bridge.diagnostics.WdaBuildReport.Delay;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.Container;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import dev.expedition.bridge.content.wda.GroundSensors;
import dev.expedition.bridge.content.wda.HopperRecovery;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Unique;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HopperBlockEntity.class)
abstract class PendingHopperMixin {
    @Unique private HopperRecovery expedition$waiting;
    @Inject(method={"saveAdditional","m_183515_"},at=@At("RETURN"),require=1,allow=1,remap=false)
    private void expedition$saveSlot(CompoundTag tag,CallbackInfo ci){
        var hopper=(HopperBlockEntity)(Object)this;
        HopperRecovery.write(hopper,tag);
        if(expedition$waiting!=null)expedition$waiting.retain(hopper,tag);
    }
    @Inject(method={"load","m_142466_"},at=@At("RETURN"),require=1,allow=1,remap=false)
    private void expedition$readSlot(CompoundTag tag,CallbackInfo ci){
        expedition$waiting=HopperRecovery.read((HopperBlockEntity)(Object)this,tag);
    }
    @Unique private static void expedition$resumeSlot(HopperBlockEntity h){
        var self=(PendingHopperMixin)(Object)h;
        if(self.expedition$waiting!=null&&self.expedition$waiting.done(h))self.expedition$waiting=null;
    }
    @Inject(method={"pushItemsTick","m_155573_"},at=@At("HEAD"),cancellable=true,require=1,allow=1,remap=false)
    private static void expedition$deferTransfer(Level level,BlockPos pos,BlockState state,HopperBlockEntity hopper,CallbackInfo ci) {
        if(WdaBuildQueue.INSTANCE.deferInventory(level,pos,Delay.HOPPER_TICK))ci.cancel();
        else expedition$resumeSlot(hopper);
    }

    @Inject(method={"entityInside","m_155567_"},at=@At("HEAD"),cancellable=true,require=1,allow=1,remap=false)
    private static void expedition$deferPickup(Level level,BlockPos pos,BlockState state,Entity entity,HopperBlockEntity hopper,CallbackInfo ci) {
        if(WdaBuildQueue.INSTANCE.deferInventory(level,pos,Delay.HOPPER_PICKUP))ci.cancel();
        else expedition$resumeSlot(hopper);
    }

    @Inject(method={"addItem(Lnet/minecraft/world/Container;Lnet/minecraft/world/entity/item/ItemEntity;)Z","m_59331_(Lnet/minecraft/world/Container;Lnet/minecraft/world/entity/item/ItemEntity;)Z"},
            at=@At("HEAD"),require=1,allow=1,remap=false)
    private static void expedition$beforeIntake(Container hopper,ItemEntity item,CallbackInfoReturnable<Boolean> ci){
        GroundSensors.collecting(hopper,item);
    }
    @Inject(method={"addItem(Lnet/minecraft/world/Container;Lnet/minecraft/world/entity/item/ItemEntity;)Z","m_59331_(Lnet/minecraft/world/Container;Lnet/minecraft/world/entity/item/ItemEntity;)Z"},
            at=@At("RETURN"),require=1,allow=1,remap=false)
    private static void expedition$afterIntake(Container hopper,ItemEntity item,CallbackInfoReturnable<Boolean> ci){
        GroundSensors.collected(hopper,item,ci.getReturnValueZ());
    }
}
