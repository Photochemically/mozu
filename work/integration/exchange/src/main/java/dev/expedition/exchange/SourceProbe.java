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
        return read(p,goal,null);
    }
    static SourceBill read(ServerPlayer p,SupplyJob goal,WorkOrder order){
        if(goal.forge())return ForgeDesk.source(p,goal,order);
        var plan=MasterDesk.additional(p,goal.track(),Map.of(),Set.of(),order);
        return price(p,Map.of(),List.of(),plan,Map.of(),order);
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
                            MasterPlan.Plan research,Map<String,Integer> spent,WorkOrder order){
        if(research!=null && order!=null)order.research(research);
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
            boolean oven=accepts(p,metal,false),blast=accepts(p,metal,true);
            if(!oven && !blast)continue;
            var sample=ForgeGuide.sample(metal.raw());
            int quantity=-spent.getOrDefault(metal.raw(),0);
            for(var s:p.getInventory().items)
                if(!s.isEmpty() && s.getCount()<=Math.min(64,s.getMaxStackSize())
                        && ItemStack.isSameItemSameTags(s,sample))quantity+=s.getCount();
            if(quantity>0){
                available.put(metal.raw(),quantity);
                int gap=forge.getOrDefault(metal.ingot(),0)+side.getOrDefault(metal.ingot(),0)
                        +(research==null?0:research.missing().getOrDefault(metal.ingot(),0));
                if(order!=null)order.smelt(metal,Math.min(gap,quantity),oven,blast);
            }
        }
        return SourceBill.price(forge,side,manual,research,available)
            .withWorkshop(spent).protect(research!=null && MidDesk.commonPending(p));
    }
}
