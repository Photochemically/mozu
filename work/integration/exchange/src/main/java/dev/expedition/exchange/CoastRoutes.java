package dev.expedition.exchange;

import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.SmokingRecipe;
import static dev.expedition.exchange.CoastPlan.*;
import static dev.expedition.exchange.FieldRation.DIVE;
import static dev.expedition.exchange.ForgeGuide.sample;
import static dev.expedition.exchange.ForgeSupply.*;

final class CoastRoutes {
    private CoastRoutes(){}
    static Routes live(ServerPlayer p){
        if(!Exchange.loaded.coast() || !RationRecipes.food(p,DIVE))throw new IllegalArgumentException("Disabled coast");
        return new Routes(wrap(p,"cod",COOKED_COD),wrap(p,"salmon",COOKED_SALMON),smoke(p,COD,COOKED_COD),smoke(p,SALMON,COOKED_SALMON),
            smoke(p,KELP,DRY),KitchenPrep.Route.BLOCK.active(p.level()),
            RationRecipes.valid(p,DIVE,FieldRation.Route.HAND),RationRecipes.valid(p,DIVE,FieldRation.Route.MIX));
    }
    private static boolean wrap(ServerPlayer p,String species,String fish){
        var step=new Step(DIVE.item,1,"","coast_wrap_"+species,"HEATED",List.of(new Feed(fish,1),
            new Feed(DRY,LEAVES),new Feed(BERRY,1),new Feed(DIVE.hand,1),new Feed(FieldRation.WRAP,1)));
        return !ForgeMachines.options(p.level(),step).isEmpty();
    }
    private static boolean smoke(ServerPlayer p,String input,String out){
        try{
            var r=p.server.getRecipeManager().byKey(ResourceLocation.parse(out+"_from_smoking")).orElse(null);
            if(!(r instanceof SmokingRecipe s) || r.getClass()!=SmokingRecipe.class || s.getCookingTime()<=0 ||
                r.getIngredients().size()!=1 || !RationRecipes.exact(r.getIngredients().get(0),input))return false;
            var result=r.getResultItem(p.level().registryAccess());
            return result.getCount()==1 && ItemStack.isSameItemSameTags(result,sample(out));
        }catch(RuntimeException|LinkageError incompatible){return false;}
    }
}
