package dev.expedition.bridge.mixin;

import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import dev.expedition.bridge.content.wda.Freight;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="com.simibubi.create.content.kinetics.belt.BeltBlockEntity",remap=false)
public abstract class BeltSwitchPathMixin {
    @Inject(method="tryInsertingFromSide",at=@At(value="INVOKE",
            target="Lcom/simibubi/create/content/kinetics/belt/transport/TransportedItemStack;copy()Lcom/simibubi/create/content/kinetics/belt/transport/TransportedItemStack;"),require=1,allow=1)
    private void expedition$beforeCopy(TransportedItemStack old,Direction direction,boolean simulate,CallbackInfoReturnable<ItemStack> ci){
        if(!simulate)Freight.copying(old,old.stack,(BlockEntity)(Object)this);
    }

    // The pinned method stores the actual copy back into argument 1.
    @Inject(method="tryInsertingFromSide",at=@At("TAIL"),require=1,allow=1)
    private void expedition$acceptedCopy(TransportedItemStack copy,Direction direction,boolean simulate,CallbackInfoReturnable<ItemStack> ci){
        if(!simulate)Freight.accepted(copy,copy.stack,ci.getReturnValue());
    }
}
