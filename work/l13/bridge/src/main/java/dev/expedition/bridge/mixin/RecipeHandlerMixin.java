package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.HandlerPath;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.wrapper.RecipeWrapper;
import org.spongepowered.asm.mixin.*;

@Mixin(value=RecipeWrapper.class,remap=false)
abstract class RecipeHandlerMixin implements HandlerPath.Layer {
    @Shadow @Final protected IItemHandlerModifiable inv;
    @Override public HandlerPath.Hop expedition$route(int index){
        return index<0?null:new HandlerPath.Hop(inv,index);
    }
}
