package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.Freight;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.item.ItemStack;
import java.util.List;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import net.minecraft.world.entity.item.ItemEntity;

@Pseudo
@Mixin(targets="com.simibubi.create.content.kinetics.belt.transport.BeltInventory",remap=false)
public abstract class BeltFreightPathMixin {
    @Shadow @Final private List<TransportedItemStack> toInsert;
    @Inject(method="addItem",at=@At("RETURN"),require=1,allow=1)
    private void expedition$queued(TransportedItemStack token,CallbackInfo ci){
        Freight.queued(token,token.stack,toInsert);
    }
    @ModifyVariable(method="eject",at=@At("STORE"),index=6,require=1,allow=1)
    private ItemEntity expedition$prepareEjection(ItemEntity item,TransportedItemStack token){
        Freight.preparing(token,item);return item;
    }
    @Inject(method="eject",at=@At("RETURN"),require=1,allow=1)
    private void expedition$ejected(TransportedItemStack token,CallbackInfo ci){
        Freight.ejected(token,token.stack);
    }
}
