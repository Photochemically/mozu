package dev.expedition.exchange;

import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;

/** Single pass over selected jobs. Never infer a missing ingredient from the displayed tag icon. */
final class SourceProbe {
    private SourceProbe(){}
    static SourceBill read(ServerPlayer p,SupplyJob goal){
        if(goal.forge())return ForgeDesk.source(p,goal);
        var plan=MasterDesk.additional(p,goal.track(),Map.of(),Set.of());
        return price(p,Map.of(),List.of(),plan,Map.of());
    }
    private static boolean accepts(ServerPlayer p,SourceBill.Metal metal,boolean blast){
        var recipe=p.server.getRecipeManager().byKey(ResourceLocation.parse(metal.recipe(blast))).orElse(null);
        if(!(recipe instanceof AbstractCookingRecipe r) || r.getClass()!=(blast?BlastingRecipe.class:SmeltingRecipe.class)
                || r.getCookingTime()<1 || r.getIngredients().size()!=1
                || !MidProbe.matches(r.getIngredients().get(0),metal.raw()))return false;
        var result=r.getResultItem(p.server.registryAccess());
        return result.getCount()==1 && ItemStack.isSameItemSameTags(result,ForgeGuide.sample(metal.ingot()));
    }
    static SourceBill price(ServerPlayer p,Map<String,Integer> forge,List<Ingredient> extra,
                            MasterPlan.Plan research,Map<String,Integer> spent){
        var side=new HashMap<String,Integer>();
        int manual=0;
        for(var cell:extra){
            if(cell.getItems().length==1){
                var sample=cell.getItems()[0];
                String id=CareerOrders.id(sample);
                if(!sample.isEmpty() && SourceBill.STOCK.contains(id) && MidProbe.matches(cell,id)){
                    side.merge(id,1,Integer::sum);
                    continue;
                }
            }
            manual++;
        }
        var available=new TreeMap<String,Integer>();
        for(var metal:SourceBill.METALS){
            if(!forge.containsKey(metal.ingot()) && !side.containsKey(metal.ingot()) && (research==null || !research.missing().containsKey(metal.ingot())))continue;
            if(!accepts(p,metal,false) && !accepts(p,metal,true))continue;
            var sample=ForgeGuide.sample(metal.raw());
            int quantity=-spent.getOrDefault(metal.raw(),0);
            for(var s:p.getInventory().items)
                if(!s.isEmpty() && s.getCount()<=Math.min(64,s.getMaxStackSize())
                        && ItemStack.isSameItemSameTags(s,sample))quantity+=s.getCount();
            if(quantity>0)available.put(metal.raw(),quantity);
        }
        return SourceBill.price(forge,side,manual,research,available)
            .withWorkshop(spent).protect(research!=null && MidDesk.commonPending(p));
    }
}
