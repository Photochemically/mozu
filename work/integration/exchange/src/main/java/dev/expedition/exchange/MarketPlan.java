package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import static dev.expedition.exchange.MarketGoods.*;
import static dev.expedition.exchange.DepotRules.MC;
import static dev.expedition.exchange.BrewPlan.*;
import static dev.expedition.exchange.Catalog.*;

/** One real menu, one selected brewing route. Receipts are never put back into the quote. */
final class MarketPlan {
    private MarketPlan(){}
    static final int FLOOR=5;
    static final String GOLD=MC+"gold_ingot",NUGGET=MC+"gold_nugget",GLOW=MC+"glowstone",POWDER=MC+"glowstone_dust";
    static int read(JsonElement data){
        var rows=entries(data,"market");
        require(rows.size()==1,"Expected one market policy");
        var r=rows.get(0).getAsJsonObject();
        fields(r,"minutes","bottles");
        require(integer(r,"bottles",9)==FLOOR,"Unexpected bottle minimum");
        return integer(r,"minutes",20);
    }

    record Routes(Set<Part> manual,boolean gold,boolean sugar,int wheel,int crusher){
        Routes{
            manual=Set.copyOf(manual);
            require((wheel==0 || wheel==3) && (crusher==0 || crusher==4),"Unexpected glowstone yield");
        }
        // Prefer the higher deterministic yield. Never count a chance roll.
        int dust(){return Math.max(wheel,crusher);}
    }
    record Basket(Map<String,Integer> free,Map<String,Integer> shortfall,Map<String,Integer> convert){
        Basket{
            free=Map.copyOf(free);shortfall=Map.copyOf(shortfall);convert=Map.copyOf(convert);
        }
        int score(){return shortfall.values().stream().mapToInt(Integer::intValue).sum();}
    }
    private static int hold(Map<String,Integer> bag,String id,int amount){
        int n=Math.min(bag.getOrDefault(id,0),amount);
        if(n>0)bag.merge(id,-n,Integer::sum);
        return amount-n;
    }
    private static void substitute(Map<String,Integer> free,Map<String,Integer> shortfall,Map<String,Integer> convert,
                                   String input,String result,int rate){
        int lack=shortfall.getOrDefault(result,0);
        if(rate==0 || lack==0)return;
        int use=Math.min((lack+rate-1)/rate,free.getOrDefault(input,0));
        if(use==0)return;
        hold(free,input,use);
        convert.put(input,use);
        if(use*rate>=lack)shortfall.remove(result);
        else shortfall.put(result,lack-use*rate);
    }
    record ListForTrip(Bill brew,Routes routes,int honey,int milk,CoastPlan.Request coast){
        ListForTrip(Bill brew,Routes routes,int honey,int milk){this(brew,routes,honey,milk,null);}
        static Bill starter(){
            return new Bill(3,0,3,0,0,List.of(),Map.of(BOTTLE,3,WART,1,FUEL,1));
        }
        Basket reserve(Map<String,Integer> owned){
            var free=new HashMap<>(owned);
            // Plants used as their own seeds. A separate melon or pumpkin is not needed with seeds on hand.
            for(var name:List.of("nether_wart","carrot","potato","sugar_cane","brown_mushroom"))hold(free,MC+name,1);
            for(var name:List.of("melon","pumpkin"))
                if(hold(free,MC+name+"_seeds",1)>0)hold(free,MC+name,1);
            var due=new LinkedHashMap<>(brew.demand());
            int jars=hold(free,CarePlan.HONEY,honey);
            int pails=hold(free,CarePlan.MILK,milk);
            if(jars>0)due.merge(BOTTLE,jars,Integer::sum);
            if(pails>0)due.merge(CarePlan.BUCKET,pails,Integer::sum);
            var bill=new Bill(0,0,0,0,0,List.of(),due);
            var supply=materials(bill,free,routes.manual);
            supply.take().forEach((id,n)->require(hold(free,id,n)==0,"Double allocation"));
            var missing=new HashMap<>(supply.missing());
            var convert=new HashMap<String,Integer>();
            if(coast!=null){
                var order=coast.plan(free);
                order.held.forEach((id,n)->require(hold(free,id,n)==0,"Double use of catch"));
                order.missing.forEach((id,n)->missing.merge(id,n,Integer::sum));
                convert.putAll(order.convert);
            }
            if(routes.gold)substitute(free,missing,convert,GOLD,NUGGET,9);
            if(routes.sugar)substitute(free,missing,convert,CarePlan.HONEY,
                routes.manual.contains(Part.SUGAR)?MC+"sugar_cane":MC+"sugar",3);
            substitute(free,missing,convert,GLOW,POWDER,routes.dust());
            return new Basket(free,missing,convert);
        }
    }

    record Line(Offer offer,int possible,int suggested){}
    record Quote(Basket start,Basket after,List<Line> rows,int spent,int income,Map<String,Integer> released){}
    static Quote quote(ListForTrip goal,Map<String,Integer> bag,Shop shop,List<Offer> offers){
        require(offers.size()<=100,"Overlong menu");
        var seen=new HashSet<Integer>();
        var start=goal.reserve(bag);
        var spare=new HashMap<>(start.free);
        var trial=new HashMap<>(bag);
        var after=start;
        var lines=new ArrayList<Line>();
        var purchases=new HashMap<String,Integer>();
        int cost=0,gain=0;
        for(var o:offers){
            if(!o.known(shop) || !seen.add(o.slot()))continue;
            int possible=o.possible(start.free);
            int selected=0;
            if(o.earns()){
                selected=o.possible(spare);
                o.charge(spare,selected);
                o.charge(trial,selected);
                gain+=selected*o.count();
            }else if(!o.displayOnly()){
                // Charge the original balance only. Test whole purchases against the outstanding bill.
                // Re-evaluate after each lot, e.g. a finished spider eye can supersede missing mushrooms.
                int limit=Math.min(o.left(),o.possible(spare));
                while(selected<limit && after.score()>0){
                    var next=new HashMap<>(trial);
                    int step=1;
                    // The first cane or mushroom starts the crop. A single-unit offer may need
                    // two purchases to make even one usable brewing ingredient.
                    if((o.result().equals(MC+"sugar_cane") || o.result().equals(MC+"brown_mushroom"))
                        && o.count()==1 && next.getOrDefault(o.result(),0)==0)step++;
                    if(selected+step>limit)break;
                    o.charge(next,step);
                    next.merge(o.result(),step*o.count(),Integer::sum);
                    var forecast=goal.reserve(next);
                    if(forecast.score()>=after.score())break;
                    trial=next;
                    after=forecast;
                    o.charge(spare,step);
                    purchases.merge(o.result(),o.count()*step,Integer::sum);
                    cost+=o.price()*step;
                    selected+=step;
                }
            }
            lines.add(new Line(o,possible,selected));
        }
        // Final free stock reflects committed sales too. Never describe surplus purchases as savings,
        // and never offer newly released ingredients to another row of this same transaction.
        after=goal.reserve(trial);
        var released=new TreeMap<String,Integer>();
        for(var item:after.free.entrySet()){
            var id=item.getKey();
            int extra=item.getValue()-spare.getOrDefault(id,0)-purchases.getOrDefault(id,0);
            if(extra>0)released.put(id,extra);
        }
        return new Quote(start,after,List.copyOf(lines),cost,gain,Map.copyOf(released));
    }
}
