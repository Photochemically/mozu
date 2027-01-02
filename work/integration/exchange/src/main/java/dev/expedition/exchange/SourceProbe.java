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
        var care=StudyCare.read(p,Set.of());
        var budget=MasterProbe.read(p,Map.of(),order==null?WorkScan.inspect(p):order.floor,care,ore(p,care.urgent()));
        var plan=MasterDesk.additional(p,goal.track(),Map.of(),Set.of(),order,budget);
        return price(p,Map.of(),List.of(),plan,Map.of(),order,budget.ore());
    }
    private static boolean accepts(ServerPlayer p,SourceBill.Metal metal,boolean blast){
        var recipe=p.server.getRecipeManager().byKey(ResourceLocation.parse(metal.recipe(blast))).orElse(null);
        if(!(recipe instanceof AbstractCookingRecipe r) || r.getClass()!=(blast?BlastingRecipe.class:SmeltingRecipe.class)
                || r.getCookingTime()<1 || r.getIngredients().size()!=1
                || !MidProbe.matches(r.getIngredients().get(0),metal.raw()))return false;
        var result=r.getResultItem(p.server.registryAccess());
        return result.getCount()==1 && ItemStack.isSameItemSameTags(result,ForgeGuide.sample(metal.ingot()));
    }
    static Map<SourceBill.Metal,StudyRoute.Ore> ore(ServerPlayer p,Map<String,Integer> blocked){
        var available=new LinkedHashMap<SourceBill.Metal,StudyRoute.Ore>();
        for(var metal:SourceBill.METALS){
            var sample=ForgeGuide.sample(metal.raw());
            int count=-blocked.getOrDefault(metal.raw(),0);
            for(var s:p.getInventory().items)
                if(!s.isEmpty()&&s.getCount()<=Math.min(64,s.getMaxStackSize())&&ItemStack.isSameItemSameTags(s,sample))
                    count+=s.getCount();
            if(count<=0)continue;
            boolean oven=accepts(p,metal,false),blast=accepts(p,metal,true);
            if(oven||blast)available.put(metal,new StudyRoute.Ore(count,oven,blast));
        }
        return available;
    }
    static SourceBill price(ServerPlayer p,Map<String,Integer> forge,List<Ingredient> extra,
                            MasterPlan.Plan research,Map<String,Integer> spent,WorkOrder order,
                            Map<SourceBill.Metal,StudyRoute.Ore> ore){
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
            int gap=forge.getOrDefault(metal.ingot(),0)+side.getOrDefault(metal.ingot(),0)
                    +(research==null?0:research.missing().getOrDefault(metal.ingot(),0));
            var o=ore.get(metal);
            if(gap<=0||o==null)continue;
            available.put(metal.raw(),o.count());
            if(order!=null)order.smelt(metal,gap,o.count(),o.furnace(),o.blast());
        }
        return SourceBill.price(forge,side,manual,research,available)
            .withWorkshop(spent).protect(research!=null && MidDesk.commonPending(p));
    }
}
