package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.HandlerPath;
import org.spongepowered.asm.mixin.*;

@Pseudo
@Mixin(targets="com.simibubi.create.foundation.blockEntity.behaviour.inventory.VersionedInventoryWrapper",remap=false)
public abstract class CreateVersionPathMixin implements HandlerPath.Layer {
    @Shadow private net.minecraftforge.items.IItemHandlerModifiable inventory;
    @Override public HandlerPath.Hop expedition$route(int index){
        return index<0?null:new HandlerPath.Hop(inventory,index);
    }
}
