package dev.expedition.bridge.mixin;

import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import dev.expedition.bridge.content.wda.Freight;
import dev.expedition.bridge.content.wda.BeltRecovery;
import com.simibubi.create.content.kinetics.belt.transport.BeltInventory;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="com.simibubi.create.content.kinetics.belt.BeltBlockEntity",remap=false)
public abstract class BeltSwitchPathMixin {
    @Shadow protected BeltInventory inventory;
    @Unique private BeltRecovery expedition$pending;
    @Inject(method="write",at=@At("TAIL"),require=1,allow=1)
    private void expedition$stamp(CompoundTag tag,boolean client,CallbackInfo ci){
        if(!client && inventory!=null && tag.contains("Inventory"))
            BeltRecovery.write((BlockEntity)(Object)this,tag,inventory.getTransportedItems(),inventory,expedition$pending);
    }
    @Inject(method="read",at=@At("RETURN"),require=1)
    private void expedition$restore(CompoundTag tag,boolean client,CallbackInfo ci){
        if(!client)expedition$pending=inventory!=null && (tag.contains("expedition_bridge:freight_v1")||tag.contains("expedition_bridge:unconfirmed_queue_v1"))
                ?BeltRecovery.read(tag,inventory.getTransportedItems()):null;
    }
    @Inject(method="tick",at=@At("HEAD"),require=1,allow=1)
    private void expedition$resume(CallbackInfo ci){
        if(expedition$pending!=null && (inventory==null ||
                expedition$pending.done((BlockEntity)(Object)this,inventory.getTransportedItems())))expedition$pending=null;
    }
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
