package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.HandlerPath;
import org.spongepowered.asm.mixin.*;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.util.inventory.WrappingItemHandler",remap=false)
public abstract class EngineerRangePathMixin implements HandlerPath.Layer {
    @Shadow @Final private net.minecraftforge.items.IItemHandler wrapped;
    @Shadow @Final private boolean allowInsert;
    @Shadow @Final private boolean allowExtract;
    // Spelling in the pinned IE 10.2.0-183 class.
    @Shadow private boolean isAcessible(int index){throw new AssertionError();}
    @Override public HandlerPath.Hop expedition$route(int index){
        return index>=0 && (allowExtract || allowInsert) && isAcessible(index)?new HandlerPath.Hop(wrapped,index):null;
    }
    @Override public boolean expedition$insertable(){return allowInsert;}
}
