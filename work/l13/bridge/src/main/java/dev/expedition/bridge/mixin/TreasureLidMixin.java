package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.TreasureLid;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.ChestBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=ChestBlock.class,remap=false)
abstract class TreasureLidMixin {
    // isChestBlockedAt still evaluates the sitting cat check. Locks, distance and loot stay vanilla.
    @Inject(method={"isBlockedChestByBlock","m_51499_"},at=@At("RETURN"),cancellable=true,require=1,allow=1,remap=false)
    private static void expedition$treasureLid(BlockGetter level,BlockPos pos,CallbackInfoReturnable<Boolean> result){
        if(result.getReturnValueZ() && TreasureLid.accessible(level,pos))result.setReturnValue(false);
    }
}
