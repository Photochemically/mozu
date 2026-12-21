package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.Freight;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraftforge.items.IItemHandler;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.api.utils.ItemUtils",remap=false)
public abstract class EngineerFreightPathMixin {
    // The first call only simulates and must never start a measurement.
    @Inject(method="lambda$tryInsertEntity$0",at=@At(value="INVOKE",ordinal=1,
            target="Lnet/minecraftforge/items/ItemHandlerHelper;insertItem(Lnet/minecraftforge/items/IItemHandler;Lnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/item/ItemStack;"),require=1,allow=1)
    private static void expedition$realInsertion(ItemEntity item,IItemHandler handler,CallbackInfo ci){
        Freight.engineering(item,handler);
    }
    @Inject(method="lambda$tryInsertEntity$0",at=@At("RETURN"),require=1,allow=1)
    private static void expedition$afterInsertion(ItemEntity item,IItemHandler handler,CallbackInfo ci){
        Freight.finish(item);
    }
}
