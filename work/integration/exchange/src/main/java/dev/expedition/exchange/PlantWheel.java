package dev.expedition.exchange;

import com.simibubi.create.AllRecipeTypes;
import com.simibubi.create.content.kinetics.crusher.CrushingRecipe;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.wrapper.RecipeWrapper;
import static dev.expedition.exchange.ForgeGuide.sample;

/** Quote only a live, winning integration recipe with a single deterministic solid output. */
final class PlantWheel {
    private PlantWheel(){}
    static int quote(ServerPlayer p,Map<String,Integer> blocks,Map<String,Integer> outputs){
        int used=0;
        for(var e:blocks.entrySet()){
            var item=sample(e.getKey());
            if(!FactoryRecipes.plainDevice(item,e.getKey()) || item.hasCraftingRemainingItem())continue;
            var bag=new ItemStackHandler(1);
            bag.setStackInSlot(0,item.copy());
            Object found=AllRecipeTypes.CRUSHING.find(new RecipeWrapper(bag),p.level()).orElse(null);
            if(!(found instanceof CrushingRecipe r) || r.getClass()!=CrushingRecipe.class
                    || !r.getId().getNamespace().equals("expedition") || r.getIngredients().size()!=1
                    || !r.getIngredients().get(0).test(item) || !r.getFluidIngredients().isEmpty()
                    || !r.getFluidResults().isEmpty() || r.getRollableResults().size()!=1)continue;
            var roll=r.getRollableResults().get(0);
            var out=roll.getStack();
            if(roll.getChance()!=1 || !WorkshopPrices.plain(out) || out.hasTag() || out.getCount()>out.getMaxStackSize())continue;
            outputs.merge(CareerOrders.id(out),Math.multiplyExact(e.getValue(),out.getCount()),Math::addExact);
            used+=e.getValue();
        }
        return used;
    }
}
