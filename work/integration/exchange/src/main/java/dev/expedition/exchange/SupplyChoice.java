package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.PrecisionPlan.*;

/** One bill per alternative. No average scrap credit, no buying an actual precision mechanism. */
final class SupplyChoice {
    private SupplyChoice(){}
    record Choice(Run run,Budget budget,Route own,Route best) {
        int missing(Route option){
            var b=option.bill();
            return budget.platesMissing()+budget.nuggetsMissing()+b.missAlloy()+b.missWood()+b.missEmeralds();
        }
        boolean improves(){
            return best.bill().lots()>0 && (best.canStart()>own.canStart() || missing(best)<missing(own));
        }
    }
    static Choice choose(int amount,double probability,Stock stock,WorkshopQuote.Offer supply){
        if(amount<1 || amount>MAX_TARGET)return null;
        var run=estimate(amount,probability);
        if(run==null)return null;
        var rows=budget(stock,run,probability,supply==null?0:supply.lots(),
                supply==null?WheelOrder.LOT.emeralds():supply.price());
        var own=rows.routes().get(0);
        var best=own;
        // An unaffordable order is useful for planning but cannot be the live recommendation.
        for(var option:rows.routes()){
            var b=option.bill();
            if(b.lots()==0 || b.missEmeralds()>0 || stock.alloy()<b.lots()*WheelOrder.LOT.input().count())continue;
            if(option.canStart()>best.canStart() || (option.canStart()>0 && option.canStart()==best.canStart()
                    && b.missAlloy()+b.missWood()<best.bill().missAlloy()+best.bill().missWood()))best=option;
        }
        return new Choice(run,rows,own,best);
    }

    private static int count(ForgePlan.Plan p){
        var use=p.use().get(ForgePlan.MECHANISM);
        return use==null?0:use.required();
    }
    static int saved(ForgePlan.Plan alternate,ForgePlan.Plan original){return count(original)-count(alternate);}
    static int conserve(List<ForgePlan.Plan> alternatives,ForgePlan.Plan chosen){
        int best=-1;
        for(int i=0;i<alternatives.size();i++){
            var next=alternatives.get(i);
            if(saved(next,chosen)<=0 || next.stones()>chosen.stones())continue;
            if(best<0 || count(next)<count(alternatives.get(best))
                    || count(next)==count(alternatives.get(best)) && next.better(alternatives.get(best)))best=i;
        }
        return best;
    }
    static Map<String,Integer> shortages(ForgeSupply.Estimate estimate){
        var deficits=new LinkedHashMap<String,Integer>();
        estimate.raw().forEach((id,line)->{if(line.missing()>0)deficits.put(id,line.missing());});
        return Collections.unmodifiableMap(deficits);
    }
    static Set<String> planned(ForgeSupply.Estimate estimate){
        var planned=new HashSet<String>(estimate.raw().keySet());
        for(var batch:estimate.batches())planned.add(batch.step().product());
        return Set.copyOf(planned);
    }
    // Only recommend the sources of materials that are still missing.
    static List<String> destinations(Set<String> missing){
        var hints=new ArrayList<String>();
        if(missing.contains(ForgeSupply.ORE) || missing.contains(ForgeGuide.INGOT))
            hints.add("末地城 · 留意以太矿，需启用神秘遗物地牢掉落，不保证出货");
        if(missing.contains("minecraft:shulker_shell"))
            hints.add("末地城 · 潜影壳可与黑曜石加工");
        if(missing.contains("minecraft:netherite_scrap") || missing.contains("#forge:ingots/netherite"))
            hints.add("下界 · 远古残骸可熔炼为下界合金碎片");
        if(missing.contains("minecraft:blaze_rod") || missing.contains("minecraft:magma_cream"))
            hints.add("下界 · 留意烈焰棒与岩浆膏");
        if(missing.contains("minecraft:dragon_breath"))hints.add("末地 · 带玻璃瓶收集龙息");
        if(missing.contains(MidGoods.THREAD) || missing.contains(MidGoods.FABRIC_ID))
            hints.add("维度门原生地牢 · 找世界纤维，箱内不保证出现");
        if(missing.contains("apotheosis:gem_dust"))hints.add("神化 · 留意可拆解的多余宝石，先保留在用宝石");
        return List.copyOf(hints);
    }
}
