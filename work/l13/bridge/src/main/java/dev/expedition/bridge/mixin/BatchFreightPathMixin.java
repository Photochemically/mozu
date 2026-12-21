package dev.expedition.bridge.mixin;

import com.simibubi.create.content.processing.recipe.ProcessingInventory;
import dev.expedition.bridge.content.wda.Freight;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import java.util.ArrayList;

@Pseudo
@Mixin(targets={"com.simibubi.create.content.kinetics.saw.SawBlockEntity","com.simibubi.create.content.kinetics.crusher.CrushingWheelControllerBlockEntity"},remap=false)
public abstract class BatchFreightPathMixin {
    @Shadow(remap=false) public ProcessingInventory inventory;
    @Unique private ItemStack expedition$input;
    @Inject(remap=false,method="applyRecipe",at=@At("HEAD"),require=1,allow=1)
    private void expedition$beforeRecipe(CallbackInfo ci){
        var stack=inventory.getStackInSlot(0);
        expedition$input=Freight.watching(stack)?stack:null;
        if(expedition$input!=null)for(int i=1;i<inventory.getSlots();i++)
            if(!inventory.getStackInSlot(i).isEmpty()){expedition$input=null;break;}
    }
    @Inject(remap=false,method="applyRecipe",at=@At("RETURN"),require=1)
    private void expedition$products(CallbackInfo ci){
        var input=expedition$input;expedition$input=null;if(input==null)return;
        var items=new ArrayList<ItemStack>();
        for(int i=0;i<inventory.getSlots();i++){
            var stack=inventory.getStackInSlot(i);if(!stack.isEmpty())items.add(stack);
        }
        if(items.size()!=1 || items.get(0)!=input)Freight.yielded(input,input,input,items,items);
    }
}
