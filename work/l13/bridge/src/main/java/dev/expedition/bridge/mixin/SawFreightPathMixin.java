package dev.expedition.bridge.mixin;

import com.simibubi.create.content.processing.recipe.ProcessingInventory;
import dev.expedition.bridge.content.wda.Freight;
import dev.expedition.bridge.content.wda.FreightMachines;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets="com.simibubi.create.content.kinetics.saw.SawBlockEntity",remap=false)
public abstract class SawFreightPathMixin {
    @Shadow public ProcessingInventory inventory;
    @Unique private ItemStack expedition$left;

    @Inject(method="insertItem",at=@At(value="INVOKE",target="Lcom/simibubi/create/content/processing/recipe/ProcessingInventory;clear()V"),require=1,allow=1)
    private void expedition$enter(ItemEntity item,CallbackInfo ci){Freight.sawEnter(item);}
    @Inject(method="insertItem",at=@At("TAIL"),require=1,allow=1)
    private void expedition$accepted(ItemEntity item,CallbackInfo ci){Freight.sawEntered(item,inventory.getStackInSlot(0));}

    @ModifyVariable(method="tick",at=@At("STORE"),index=8,require=1,allow=1)
    private ItemStack expedition$sendToBelt(ItemStack stack){
        expedition$left=null;
        FreightMachines.sawOffer((BlockEntity)(Object)this,stack);return stack;
    }
    @ModifyVariable(method="tick",at=@At(value="STORE",ordinal=0),index=9,require=1,allow=1)
    private ItemStack expedition$leftover(ItemStack stack){expedition$left=stack;return stack;}
    @Inject(method="tick",at=@At(value="INVOKE",target="Lcom/simibubi/create/content/processing/recipe/ProcessingInventory;setStackInSlot(ILnet/minecraft/world/item/ItemStack;)V",ordinal=1,shift=At.Shift.AFTER),require=1,allow=1)
    private void expedition$sent(CallbackInfo ci){
        if(expedition$left!=null)FreightMachines.sawSent((BlockEntity)(Object)this,expedition$left);
        expedition$left=null;
    }
    @ModifyVariable(method="tick",at=@At("STORE"),index=10,require=1,allow=1)
    private ItemEntity expedition$air(ItemEntity e){
        FreightMachines.sawThrow((BlockEntity)(Object)this,e);return e;
    }
    @Inject(method="tick",at=@At(value="INVOKE",target="Lcom/simibubi/create/content/processing/recipe/ProcessingInventory;clear()V",shift=At.Shift.AFTER),require=1,allow=1)
    private void expedition$cleared(CallbackInfo ci){
        if(inventory.isEmpty())FreightMachines.sawClear((BlockEntity)(Object)this);
    }
}
