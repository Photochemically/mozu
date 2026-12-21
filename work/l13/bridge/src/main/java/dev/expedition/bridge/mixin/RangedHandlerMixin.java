package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.HandlerPath;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.wrapper.RangedWrapper;
import org.spongepowered.asm.mixin.*;

@Mixin(value=RangedWrapper.class,remap=false)
abstract class RangedHandlerMixin implements HandlerPath.Layer {
    @Shadow @Final private IItemHandlerModifiable compose;
    @Shadow @Final private int minSlot;
    @Shadow @Final private int maxSlot;
    @Override public HandlerPath.Hop expedition$route(int index){
        return HandlerPath.range(compose,minSlot,maxSlot,index);
    }
}
