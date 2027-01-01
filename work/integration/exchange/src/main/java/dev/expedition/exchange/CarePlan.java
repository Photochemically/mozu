package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import static dev.expedition.exchange.Catalog.*;
import static dev.expedition.exchange.DepotRules.MC;

/** A reserve is a suggestion, never a transfer. Future containers and tank contents are not stock. */
final class CarePlan {
    private CarePlan(){}
    static final String HONEY=MC+"honey_bottle",MILK=MC+"milk_bucket",BLOCK=MC+"honey_block",
        GLASS=MC+"glass",IRON=MC+"iron_ingot",EMPTY=MC+"glass_bottle",BUCKET=MC+"bucket";
    record Rule(int honey,int milk){
        static final Rule OFF=new Rule(0,0);
        Rule {
            require(honey==0 && milk==0 || honey>=1 && honey<=2 && milk==1,"Invalid care reserve");
        }
        boolean enabled(){return honey>0;}
        // Honey stacks. A second milk pail would take up another slot.
        int bottles(boolean longer){return longer?2*honey:honey;}
    }
    static Rule read(JsonElement data){
        var rows=entries(data,"care");
        require(rows.size()==1,"Expected one care policy");
        var row=rows.get(0).getAsJsonObject();
        fields(row,"honey","milk");
        return new Rule(integer(row,"honey",2),integer(row,"milk",1));
    }
    record Need(int target,int held,int gap,int spare){
        static Need of(int goal,int stock){
            require(goal>=0 && goal<=4 && stock>=0 && stock<=41*64,"Unexpected supplies");
            return new Need(goal,Math.min(goal,stock),Math.max(0,goal-stock),Math.max(0,stock-goal));
        }
    }
    record Pack(Need honey,Need milk){
        static Pack of(Rule rule,boolean longer,Map<String,Integer> bag){
            return new Pack(Need.of(rule.bottles(longer),bag.getOrDefault(HONEY,0)),Need.of(rule.milk,bag.getOrDefault(MILK,0)));
        }
    }
    record Vessel(int needed,int held,int crafts,int material,int extra,int missing){
        static Vessel plan(int need,int available,int raw,int yield,boolean recipe){
            require(need>=0 && need<=4 && available>=0 && raw>=0 && (yield==1 || yield==3),"Invalid container plan");
            int held=Math.min(need,available);
            int batches=recipe?(need-held+yield-1)/yield:0;
            return new Vessel(need,held,batches,3*batches,Math.max(0,held+batches*yield-need),
                recipe?Math.max(0,3*batches-raw):need-held);
        }
    }

    // Alternative to supplying finished stock. Hold only the vessels/ingredients physically present.
    static void kit(StationPlan plan,Rule rule,Set<BrewPlan.Part> routes){
        require(rule.enabled(),"Care packs disabled");
        var r=plan.row(StationPlan.Job.SHOP);
        r.title=DepotTask.Purpose.CARE.title;
        supply(plan,r,HONEY,rule.bottles(true),EMPTY,GLASS,3,routes.contains(BrewPlan.Part.BOTTLES));
        supply(plan,r,MILK,rule.milk,BUCKET,IRON,1,routes.contains(BrewPlan.Part.BUCKET));
        r.notes.add("按长途备货。空瓶要另取蜂蜜，空桶要另接牛奶。收好成品再复查。");
    }
    private static void supply(StationPlan plan,StationPlan.Row r,String filled,int goal,
                               String empty,String material,int yield,boolean valid){
        r.targets.put(filled,goal);
        int gap=plan.draw(r,filled,goal);
        if(gap==0)return;
        r.gap(filled,gap);
        var v=Vessel.plan(gap,plan.left(empty),plan.left(material),yield,valid);
        var input=new LinkedHashMap<String,Integer>();
        if(v.held>0 || !valid)input.put(empty,valid?v.held:gap);
        if(v.crafts>0){
            input.put(material,v.material);
            if(v.missing==0)r.make("手作容器",empty,v.crafts*yield,v.extra);
        }
        plan.option(r,filled,gap,input);
        r.notes.add((filled.equals(HONEY)?"另采蜜或装瓶 ×":"另挤奶或灌桶 ×")+gap+"。");
    }

    enum Drink { HONEY_BOTTLE, MILK_BUCKET }
    static Drink spent(String before,int from,String after,int to,boolean sameData){
        if(from==1 && to==1){
            if(MILK.equals(before) && BUCKET.equals(after))return Drink.MILK_BUCKET;
            if(HONEY.equals(before) && EMPTY.equals(after))return Drink.HONEY_BOTTLE;
        }
        return HONEY.equals(before) && from>1 && from<=16 && HONEY.equals(after) && to==from-1 && sameData
            ?Drink.HONEY_BOTTLE:null;
    }

    record Sugar(int bottles,int replaced,int extra){}
    static Sugar substitute(int requested,int spare){
        require(requested>=0 && requested<=64 && spare>=0 && spare<=41*64,"Invalid sugar quote");
        int bottles=Math.min(spare,(requested+2)/3);
        int replaced=Math.min(bottles*3,requested);
        return new Sugar(bottles,replaced,bottles*3-replaced);
    }

    record Risk(boolean poison,int milkHarm,int milkOther,int unknown){
        boolean warn(){return milkOther>0 || unknown>0;}
        String hint(){
            if(poison)return "蜂蜜可单独解中毒。牛奶可能同时清掉其他效果。";
            if(milkHarm>0)return warn()?"牛奶可能连同增益或其他状态一起清除。":"有负面效果可尝试用牛奶解除。";
            return unknown>0?"部分效果无法核实，别依赖牛奶清除。":"目前未见可用牛奶解除的负面效果。";
        }
    }
    record Effect(boolean poison,boolean harmful,boolean accepts,boolean known){}
    static Risk assess(List<Effect> active,int skipped){
        int harm=0,other=0,unknown=skipped;
        boolean poison=false;
        for(var e:active){
            poison|=e.poison;
            if(!e.known)unknown++;
            else if(e.accepts){
                if(e.harmful)harm++;else other++;
            }
        }
        return new Risk(poison,harm,other,unknown);
    }
}
