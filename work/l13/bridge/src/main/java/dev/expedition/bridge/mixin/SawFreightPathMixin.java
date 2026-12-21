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
import java.util.ArrayList;

@Pseudo
@Mixin(targets="com.simibubi.create.content.kinetics.saw.SawBlockEntity",remap=false)
public abstract class SawFreightPathMixin {
    @Shadow public ProcessingInventory inventory;
    @Unique private ItemStack expedition$input;
    @Unique private ItemStack expedition$left;

    @Inject(method="insertItem",at=@At(value="INVOKE",target="Lcom/simibubi/create/content/processing/recipe/ProcessingInventory;clear()V"),require=1,allow=1)
    private void expedition$enter(ItemEntity item,CallbackInfo ci){Freight.sawEnter(item);}
    @Inject(method="insertItem",at=@At("TAIL"),require=1,allow=1)
    private void expedition$accepted(ItemEntity item,CallbackInfo ci){Freight.sawEntered(item,inventory.getStackInSlot(0));}

    @Inject(method="applyRecipe",at=@At("HEAD"),require=1,allow=1)
    private void expedition$beforeRecipe(CallbackInfo ci){
        var stack=inventory.getStackInSlot(0);
        expedition$input=Freight.watching(stack)?stack:null;
        if(expedition$input!=null)for(int i=1;i<inventory.getSlots();i++)
            if(!inventory.getStackInSlot(i).isEmpty()){expedition$input=null;break;}
    }
    @Inject(method="applyRecipe",at=@At("RETURN"),require=1)
    private void expedition$products(CallbackInfo ci){
        var input=expedition$input;expedition$input=null;if(input==null)return;
        var items=new ArrayList<ItemStack>();
        for(int i=0;i<inventory.getSlots();i++){
            var stack=inventory.getStackInSlot(i);if(!stack.isEmpty())items.add(stack);
        }
        if(items.size()!=1 || items.get(0)!=input)Freight.yielded(input,input,input,items,items);
    }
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
