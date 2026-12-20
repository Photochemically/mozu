package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.WdaBuildQueue;
import dev.expedition.bridge.diagnostics.WdaBuildReport.Delay;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HopperBlockEntity.class)
abstract class PendingHopperMixin {
    @Inject(method={"pushItemsTick","m_155573_"},at=@At("HEAD"),cancellable=true,require=1,allow=1,remap=false)
    private static void expedition$deferTransfer(Level level,BlockPos pos,BlockState state,HopperBlockEntity hopper,CallbackInfo ci) {
        if(WdaBuildQueue.INSTANCE.deferInventory(level,pos,Delay.HOPPER_TICK))ci.cancel();
    }

    @Inject(method={"entityInside","m_155567_"},at=@At("HEAD"),cancellable=true,require=1,allow=1,remap=false)
    private static void expedition$deferPickup(Level level,BlockPos pos,BlockState state,Entity entity,HopperBlockEntity hopper,CallbackInfo ci) {
        if(WdaBuildQueue.INSTANCE.deferInventory(level,pos,Delay.HOPPER_PICKUP))ci.cancel();
    }
}
