package dev.expedition.bridge.mixin;

import com.simibubi.create.content.processing.basin.*;
import dev.expedition.bridge.content.wda.BasinFreight;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.item.crafting.Recipe;

@Pseudo
@Mixin(targets="com.simibubi.create.content.processing.basin.BasinRecipe",remap=false)
public abstract class BasinProcessPathMixin {
    @Inject(method="apply(Lcom/simibubi/create/content/processing/basin/BasinBlockEntity;Lnet/minecraft/world/item/crafting/Recipe;Z)Z",at=@At("HEAD"),require=1,allow=1)
    private static void expedition$beforeRecipe(BasinBlockEntity tile,Recipe<?> recipe,boolean simulation,CallbackInfoReturnable<Boolean> ci){
        if(simulation||!BasinFreight.observing())return;
        if(recipe instanceof BasinRecipe b&&!b.getFluidIngredients().isEmpty()){
            int required=b.getFluidIngredients().size()==1&&dev.expedition.bridge.content.wda.BasinWater.DOUGH.equals(recipe.getId().toString())
                    ?b.getFluidIngredients().get(0).getRequiredAmount():0;
            BasinFreight.start(tile,true,required);
        }else BasinFreight.start(tile,false,0);
    }
    @Inject(method="apply(Lcom/simibubi/create/content/processing/basin/BasinBlockEntity;Lnet/minecraft/world/item/crafting/Recipe;Z)Z",at=@At("RETURN"),require=1)
    private static void expedition$recipeResult(BasinBlockEntity tile,Recipe<?> recipe,boolean simulation,CallbackInfoReturnable<Boolean> ci){
        if(!simulation)BasinFreight.finish(tile,ci.getReturnValueZ());
    }
}
