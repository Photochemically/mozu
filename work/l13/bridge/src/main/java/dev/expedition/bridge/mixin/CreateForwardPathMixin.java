package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.HandlerPath;
import org.spongepowered.asm.mixin.*;

@Pseudo
@Mixin(targets="com.simibubi.create.foundation.item.ItemHandlerWrapper",remap=false)
public abstract class CreateForwardPathMixin implements HandlerPath.Layer {
    @Shadow private net.minecraftforge.items.IItemHandlerModifiable wrapped;
    @Override public HandlerPath.Hop expedition$route(int index){
        return index<0?null:new HandlerPath.Hop(wrapped,index);
    }
}
