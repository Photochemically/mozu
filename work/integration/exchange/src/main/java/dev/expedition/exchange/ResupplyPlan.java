package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.JourneyBook.Stock;
import static dev.expedition.exchange.HaulPlan.Reason;

/** One personal bill. Dry ingredients for a possible fluid run stay out of surplus,
 * but no output of that run counts as available for a warehouse request. */
record ResupplyPlan(Mode mode,Stock target,Stock ready,ProvisionOrder.Routes routes,ProvisionOrder order) {
    static ResupplyPlan reserve(Mode mode,Stock target,Stock ready,HaulPlan.Planner planner,ProvisionOrder.Routes routes){
        var pack=new ProvisionOrder.Pack(ready.lights(),ready.meals(),ready.powders(),planner.ordinary());
        var order=new ProvisionOrder(mode,new Departure.Target(target.lights(),target.meals(),target.powders()),
            List.of(pack),routes);
        var inputs=new LinkedHashMap<>(order.assigned.get(0));
        // An ingredient like prismarine shards may appear in two production steps.
        for(var grind:order.grind){
            String id=grind.input().id();
            planner.hold(id,grind.units(),Reason.POWDER);
            inputs.merge(id,-grind.units(),Integer::sum);
        }
        var food=FieldRation.valueOf(mode.name());
        var cooking=Set.of(food.food,food.hand,food.basin,FieldRation.WRAP);
        inputs.forEach((id,n)->planner.hold(id,n,cooking.contains(id) || order.shore.held.containsKey(id)?Reason.MEAL:Reason.LIGHT));
        order.afterFluid.get(0).forEach((id,n)->planner.hold(id,n,Reason.FLUID));
        return new ResupplyPlan(mode,target,ready,routes,order);
    }
    static String list(Stock s){
        var parts=new StringJoiner(" · ");
        if(s.lights()>0)parts.add("照明 "+s.lights());
        if(s.meals()>0)parts.add("行粮 "+s.meals());
        if(s.powders()>0)parts.add("显迹粉 "+s.powders());
        return parts.length()==0?"无":parts.toString();
    }
    Stock make(){
        return new Stock(order.lamps.added(mode==Mode.DIVE),order.prepared(),order.powderOutput());
    }
    Stock gaps(boolean full){
        var need=target.missing(ready);
        return full?need:need.missing(make());
    }
    Stock afterFluid(){
        return gaps(false).missing(new Stock(0,order.conditional.total(),0));
    }
}
