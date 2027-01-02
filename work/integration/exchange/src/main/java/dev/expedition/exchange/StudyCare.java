package dev.expedition.exchange;

import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** Physical plain stock only. The forge already budgets certain slots, including major restorations. */
record StudyCare(Map<String,Integer> urgent,Map<String,Integer> routine,boolean limited){
    static final StudyCare NONE=new StudyCare(Map.of(),Map.of(),false);
    StudyCare {
        urgent=SourceBill.positive(urgent);
        routine=SourceBill.positive(routine);
    }
    static StudyCare read(ServerPlayer p,Set<String> covered){
        if(!Exchange.loaded.roster())return NONE;
        var shelf=new RepairShelf(p,false);
        return plan(shelf.jobs,shelf.counts,covered,!shelf.notes.isEmpty());
    }
    static StudyCare plan(List<RepairRoster.Job> equipped,Map<RepairRoster.Supply,Integer> available,
                          Set<String> covered,boolean partial){
        var jobs=equipped.stream().filter(j->!covered.contains(j.place())).toList();
        var stock=new HashMap<RepairRoster.Supply,Integer>();
        available.forEach((key,n)->{
            if(key.equals(RepairRoster.Supply.plain(key.id())))stock.put(key,n);
        });
        var repairs=RepairRoster.compare(jobs,stock).plain();
        var urgent=new TreeMap<String,Integer>();
        var routine=new TreeMap<String,Integer>();
        for(var row:repairs.rows()){
            if(row.draws().isEmpty())partial=true;
            var totals=row.job().critical()?urgent:routine;
            for(var draw:row.draws())if(draw.allocated()>0)
                totals.merge(draw.step().material().id(),draw.allocated(),Math::addExact);
        }
        return new StudyCare(urgent,routine,partial||repairs.limited());
    }
    Map<String,Integer> exclude(Map<String,Integer> committed){
        var counts=new HashMap<>(committed);
        urgent.forEach((id,n)->counts.merge(id,n,Math::addExact));
        return counts;
    }
    // Split a copy only if some units were held. Never shrink a player's stack.
    static ItemStack residual(ItemStack stack,String id,Map<String,Integer> held){
        if(!held.containsKey(id)||stack.getCount()>Math.min(64,stack.getMaxStackSize())
                ||!ItemStack.isSameItemSameTags(stack,ForgeGuide.sample(id)))return stack;
        int left=MasterPlan.remaining(held,id,stack.getCount());
        return left==stack.getCount()?stack:stack.copyWithCount(left);
    }
}
