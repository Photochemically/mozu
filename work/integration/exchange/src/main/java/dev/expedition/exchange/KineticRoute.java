package dev.expedition.exchange;

import com.simibubi.create.content.kinetics.press.PressingRecipe;
import com.simibubi.create.content.kinetics.saw.CuttingRecipe;
import com.simibubi.create.content.processing.recipe.ProcessingRecipe;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Look up the named Create alternative. A saw can also have other selected recipes. */
final class KineticRoute {
    private KineticRoute(){}
    static int duration(Level level,String path,ItemStack in,String output,int amount,boolean cutting){
        var raw=level.getRecipeManager().byKey(ResourceLocation.parse("create:"+path)).orElse(null);
        if(!(raw instanceof ProcessingRecipe<?> r) || raw.getClass()!=(cutting?CuttingRecipe.class:PressingRecipe.class)
                || r.getIngredients().size()!=1 || !r.getIngredients().get(0).test(in)
                || !r.getFluidIngredients().isEmpty() || !r.getFluidResults().isEmpty()
                || r.getRollableResults().size()!=1)return -1;
        var out=r.getRollableResults().get(0);
        var stack=out.getStack();
        if(out.getChance()!=1 || stack.getCount()!=amount || !WorkshopPrices.plain(stack)
                || !CareerOrders.id(stack).equals(output))return -1;
        return r.getProcessingDuration();
    }
}
