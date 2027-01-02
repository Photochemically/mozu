package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.DepotRules.MC;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.JourneyBook.Stock;
import static dev.expedition.exchange.StationPlan.Job;

/** Credit finished goods first. Personal production and barrel production use disjoint inventories. */
record StationTrip(Mode mode,boolean extended) {
    static final StationTrip AUTO=new StationTrip(null,false);
    StationTrip {
        if(mode==null && extended)throw new IllegalArgumentException();
    }
    String key(){return mode==null?"":mode.key()+(extended?" long":"");}
    String title(){return mode.title+(extended?"长途":"短途");}
    private int light(StationPlan plan,StationPlan.Row row,Set<String> candidates,int count){
        for(var id:new TreeSet<>(candidates))count=plan.draw(row,MC+id,count);
        return count;
    }
    void apply(StationPlan plan,Stock goal,Stock carried,ProvisionOrder.Routes routes,boolean rations){
        apply(plan,goal,carried,routes,rations,null);
    }
    void apply(StationPlan plan,Stock goal,Stock carried,ProvisionOrder.Routes routes,boolean rations,TransitDesk.Match match){
        apply(plan,goal,carried,routes,rations,match,null);
    }
    void apply(StationPlan plan,Stock goal,Stock carried,ProvisionOrder.Routes routes,boolean rations,
               TransitDesk.Match match,StationSupply supply){
        var row=plan.row(Job.TRIP);
        if(match==null && supply!=null)goal=supply.target();
        row.title=title();
        var need=match==null?goal.missing(carried):match.quick();
        row.notes.add((match==null?"随身成品抵扣后还需 ":"同程快补 · 随身可制及装备暂缓后还需 ")+ResupplyPlan.list(need));
        var ration=FieldRation.valueOf(mode.name());
        var find=FieldFind.valueOf(mode.name());
        boolean wet=mode==Mode.DIVE;
        int lights=need.lights();
        if(lights>0)row.targets.put(MC+(wet?"lantern":"torch"),lights);
        if(need.meals()>0 && rations)row.targets.put(ration.item,need.meals());
        if(need.powders()>0)row.targets.put(find.item,need.powders());
        if(!wet)lights=light(plan,row,DepartureLights.DRY,lights);
        lights=light(plan,row,DepartureLights.WET,lights);
        int meals=rations?plan.draw(row,ration.item,need.meals()):need.meals();
        int powders=plan.draw(row,find.item,need.powders());
        row.picked=need.missing(new Stock(lights,meals,powders));
        if(match!=null){
            row.packing=match.prepared(); // Already deducted in quick(). Do not subtract again.
            var hold=ReturnOrder.postpone(need,row.picked,match.waiting());
            row.waiting=hold;
            if(!hold.empty()){
                row.notes.add("另有待收 "+ResupplyPlan.list(hold)+"，未计入现货，暂不重复备料。");
                lights-=hold.lights();
                meals-=hold.meals();
                powders-=hold.powders();
            }
        }else if(supply!=null){
            var gap=new Stock(lights,meals,powders);
            row.packing=supply.after(plan.usedEarlier).forGap(mode,gap,routes);
            row.fromFreeBag=true;
            var rest=gap.missing(row.packing.make());
            lights=rest.lights();
            meals=rest.meals();
            powders=rest.powders();
        }
        var order=new ProvisionOrder(mode,new Departure.Target(lights,meals,powders),
            List.of(new ProvisionOrder.Pack(0,0,0,plan.remaining())),routes);
        order.assigned.get(0).forEach((id,n)->plan.hold(row,id,n));
        var lamps=order.lamps;
        int surplus=Math.max(0,lamps.added(wet)-lights);
        row.make("火把 ×"+lamps.batches()+" 批",MC+"torch",lamps.batches()*4,
            wet?Math.max(0,lamps.batches()*4+order.used(MC+"torch")-lamps.lanterns()):surplus);
        row.make("手作",MC+"lantern",lamps.lanterns(),0);
        row.make("手作",MC+"glowstone",lamps.glow(),0);
        row.make("手作",MC+"sea_lantern",lamps.sea(),0);
        row.gap(MC+(wet?"lantern":"torch"),lamps.shortfall());
        if(lamps.shortfall()>0)row.notes.add(wet?"灯笼缺口也可补其他水下光源。":"火把缺口也可补其他光源。");
        if(order.food.total()>0){
            row.make("手作 "+order.food.hand()+" / 热搅拌 "+order.food.mix(),ration.item,
                order.food.total(),Math.max(0,order.food.total()-meals));
        }
        if(order.shore.local()>0){
            order.shore.processes(row);
            row.make("沿海加热搅拌",ration.item,order.shore.local(),0);
            row.notes.add(order.shore.instructions()+"。");
        }
        int powder=0;
        for(var grind:order.grind){
            int excess=Math.max(0,powder+grind.output()-powders);
            row.make(grind.mill()?"磨制":"粉碎 "+grind.cost()+" FE",find.item,grind.output(),excess);
            powder+=grind.output();
        }
        row.gap(find.item,powders-powder);
        if(order.missingMeals>0){
            if(rations)row.gap(ration.item,order.missingMeals);
            else row.notes.add("行粮未启用，另备"+ration.label+"饮用药水 ×"+order.missingMeals);
        }
        if(order.basesToProcess>0){
            order.afterFluid.get(0).forEach((id,n)->plan.hold(row,id,n));
            int units=order.basesToProcess;
            String fee=routes.spout()>0?String.valueOf(units*routes.spout()):"";
            if(routes.bottle())fee+=(fee.isEmpty()?"":" 或 ")+250*units;
            row.notes.add("若另供"+ration.base().label()+" "+fee+" mB，可再做 "+order.conditional.total()+" 包");
            row.notes.add("已留干料，供液前仍列缺口。供液后勿重复补货。");
        }
        int remaining=Math.max(0,order.missingMeals-order.conditional.total());
        if(rations && remaining>0 && (routes.hand() || routes.hot())){
            boolean mix=routes.hot() && (!routes.hand() || remaining>=2);
            int runs=mix?(remaining+1)/2:remaining;
            var bill=Map.of(ration.food,mix?2*runs:runs,mix?ration.basin:ration.hand,runs,FieldRation.WRAP,runs);
            plan.option(row,ration.item,remaining,bill);
            row.notes.add("行粮替代方案 · "+(mix?"热搅拌":"手作")+" ×"+runs);
        }
        if(lamps.shortfall()>0){
            if(wet && routes.lamps().contains(Departure.Lamp.GLOWSTONE)){
                plan.option(row,MC+"lantern",lamps.shortfall(),Map.of(MC+"glowstone_dust",4*lamps.shortfall()));
                row.notes.add("水下补灯可用等量荧石方块。");
            }else if(!wet && (routes.lamps().contains(Departure.Lamp.TORCH) || !routes.deploy().isEmpty())){
                int runs=(lamps.shortfall()+3)/4;
                var bill=new LinkedHashMap<String,Integer>();
                bill.put(FieldMachines.STICK,runs);
                var fuels=List.of(FieldMachines.COAL,FieldMachines.CHARCOAL).stream()
                    .filter(id->routes.lamps().contains(Departure.Lamp.TORCH) || routes.deploy().contains(id)).toList();
                int fuel=runs;
                for(String id:fuels){
                    int n=Math.min(fuel,plan.left(id));
                    if(n>0)bill.put(id,n);
                    fuel-=n;
                }
                if(fuel>0)bill.merge(fuels.get(0),fuel,Integer::sum);
                plan.option(row,MC+"torch",lamps.shortfall(),bill);
                row.notes.add("补做火把 ×"+runs+" 批，每批四支。");
            }
        }
        if(wet)row.notes.add("普通火把仅供制灯。穿戴和供气另查。");
    }
}
