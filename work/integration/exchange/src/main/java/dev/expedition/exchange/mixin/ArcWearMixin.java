package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.api.multiblocks.blocks.env.IMultiblockContext;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic;
import dev.expedition.exchange.ArcWear;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic", remap=false)
abstract class ArcWearMixin {
    @Inject(method="tickServer", at=@At(value="RETURN", ordinal=0), remap=false, require=1, allow=1)
    private void exchange$emptyBuffer(IMultiblockContext<ArcFurnaceLogic.State> context, CallbackInfo ci) {
        ArcWear.onEarlyReturn(context.getState());
    }
}
