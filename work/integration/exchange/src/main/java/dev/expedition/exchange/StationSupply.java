package dev.expedition.exchange;

import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import static dev.expedition.exchange.JourneyBook.Stock;
import static dev.expedition.exchange.TravelRecord.Focus;

/** Snapshot shared by the loose-stock bill and its sealed-parcel projection.
 * The two inventories never form one crafting grid. */
record StationSupply(Stock target,Map<String,Integer> free,Map<String,Integer> protectedItems) {
    StationSupply {
        free=Map.copyOf(free);
        protectedItems=Map.copyOf(protectedItems);
    }
    record Prepared(Stock make,Map<String,Integer> keep,Map<String,Integer> ingredients) {
        static final Prepared NONE=new Prepared(ReturnOrder.NONE,Map.of(),Map.of());
        Prepared {
            keep=Map.copyOf(keep);
            ingredients=Map.copyOf(ingredients);
        }
        static Prepared of(ResupplyPlan bill,Map<String,Integer> protectedItems){
            var inputs=bill.order().assigned.get(0);
            var keep=new LinkedHashMap<>(protectedItems);
            inputs.forEach((id,n)->keep.merge(id,n,Integer::sum));
            return new Prepared(ResupplyIntent.min(bill.make(),bill.target().missing(bill.ready())),keep,inputs);
        }
    }
    static Map<String,Integer> protectedStock(HaulPlan.Planner planner){
        var kept=new LinkedHashMap<String,Integer>();
        for(var h:planner.finish().holds())kept.merge(h.id(),h.count(),Integer::sum);
        return kept;
    }
    static StationSupply home(ServerPlayer p){
        var base=HaulBag.atHome(p);
        if(base.bad())return null;
        return new StationSupply(ReturnOrder.NONE,base.planner().ordinary(),protectedStock(base.planner()));
    }
    StationSupply reserveRepair(Map<String,Integer> urgent){
        if(urgent.isEmpty())return this;
        var keep=new HashMap<>(protectedItems);
        urgent.forEach((id,n)->keep.merge(id,n,Integer::sum));
        return new StationSupply(target,less(urgent),keep);
    }
    Map<String,Integer> less(Map<String,Integer> earlier){
        if(earlier.isEmpty())return free;
        var left=new HashMap<>(free);
        earlier.forEach((id,n)->left.computeIfPresent(id,(k,count)->count>n?count-n:null));
        return left;
    }
    StationSupply after(Map<String,Integer> earlier){
        return earlier.isEmpty()?this:new StationSupply(target,less(earlier),protectedItems);
    }
    static StationSupply read(ServerPlayer p,StationTrip trip,DepartureBag bag,TransitDesk.Match match){
        if(trip==null || bag.skipped!=0)return null;
        // A matching return bill already paid for its personal crafts, including its conditional dry inputs.
        if(match!=null)return new StationSupply(ReturnOrder.NONE,match.surplus(),match.prepared().keep());
        var mode=trip.mode();
        var plan=new PackingPlan(mode,trip.extended(),Focus.ALL,0,0,0,false,false,false);
        if(JourneyLog.enabled() && TravelDesk.enabled()){
            var data=Exchange.ledger(p);
            var live=data==null?null:JourneyBook.get(data,p.getUUID(),false);
            if(live!=null && live.mode()==mode && live.extended()==trip.extended()){
                var notes=TravelRecord.find(data,live,false);
                if(notes!=null && TravelDesk.accepts(mode,notes.focus()))
                    plan=PackingPlan.inspect(p,mode,trip.extended(),notes.focus());
            }
        }
        var base=HaulBag.collect(p,null,plan,bag);
        if(base.bad() || plan.uncertain())return null;
        var target=plan.target(bag.target(mode,trip.extended()));
        HaulBag.protect(base,bag,mode,target,plan);
        return new StationSupply(target,base.planner().ordinary(),protectedStock(base.planner()));
    }
    Prepared forGap(FieldKits.Mode mode,Stock gap,ProvisionOrder.Routes routes){
        if(gap.empty() || free.isEmpty())return new Prepared(ReturnOrder.NONE,protectedItems,Map.of());
        var order=new ProvisionOrder(mode,new Departure.Target(gap.lights(),gap.meals(),gap.powders()),
            List.of(new ProvisionOrder.Pack(0,0,0,free)),routes);
        // A conditional fluid run is neither finished stock nor an immediate personal craft.
        return Prepared.of(new ResupplyPlan(mode,gap,ReturnOrder.NONE,routes,order),protectedItems);
    }
}
