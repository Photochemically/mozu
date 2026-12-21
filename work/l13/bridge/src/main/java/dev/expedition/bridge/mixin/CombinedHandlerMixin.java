package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.HandlerPath;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.wrapper.CombinedInvWrapper;
import org.spongepowered.asm.mixin.*;

@Mixin(value=CombinedInvWrapper.class,remap=false)
abstract class CombinedHandlerMixin implements HandlerPath.Layer {
    @Shadow @Final protected IItemHandlerModifiable[] itemHandler;
    @Shadow @Final protected int[] baseIndex;
    @Shadow @Final protected int slotCount;
    @Override public HandlerPath.Hop expedition$route(int index){
        return HandlerPath.combined(itemHandler,baseIndex,slotCount,index);
    }
}
