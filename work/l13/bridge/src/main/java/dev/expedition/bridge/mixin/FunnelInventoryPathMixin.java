package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.Freight;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;

@Pseudo
@Mixin(targets="com.simibubi.create.foundation.blockEntity.behaviour.inventory.InvManipulationBehaviour",remap=false)
public abstract class FunnelInventoryPathMixin {
    @ModifyVariable(method="extract(Lcom/simibubi/create/foundation/item/ItemHelper$ExtractionCountMode;ILjava/util/function/Predicate;)Lnet/minecraft/world/item/ItemStack;",
            at=@At("STORE"),index=5,require=1,allow=1)
    private IItemHandler expedition$selectedExtractor(IItemHandler handler){
        dev.expedition.bridge.content.wda.ExternalDraw.selected(handler);return handler;
    }
    @ModifyVariable(method="insert",at=@At("STORE"),index=3,require=1,allow=1)
    private IItemHandler expedition$funnelTarget(IItemHandler handler,ItemStack stack){
        Freight.funnelTarget(stack,handler);return handler;
    }
}
