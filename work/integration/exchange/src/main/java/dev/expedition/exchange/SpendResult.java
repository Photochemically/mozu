package dev.expedition.exchange;

import java.util.*;
import net.minecraft.world.entity.EquipmentSlot;
import static dev.expedition.exchange.GearOutcome.Piece;
import static dev.expedition.exchange.WorkReceipt.*;
import static dev.expedition.exchange.SpendPlan.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.MidPlan.Way;

/** Net changes in personal holdings. A take is supporting evidence, never proof of payment. */
final class SpendResult {
    private SpendResult(){}
    static final String BUCKET="minecraft:bucket",WATER="minecraft:water_bucket";
    record Recipe(Target target,EquipmentSlot slot){}
    record Pocket(Map<String,Integer> ordinary,Map<String,Integer> all){
        Pocket {ordinary=Map.copyOf(ordinary);all=Map.copyOf(all);}
        int units(String id){return ordinary.getOrDefault(id,0);}
        int count(String id){return all.getOrDefault(id,0);}
        int family(String id){return count(id)+(id.equals(BUCKET)?count(WATER):0);}
    }
    record Gain(Recipe recipe,int count,int batches){
        String item(){return recipe.target.item();}
    }
    static Gain gain(Recipe recipe,Pocket start,Pocket end,int taken){
        var t=recipe.target;
        String id=t.item();
        // Repairing an old piece or emptying a water bucket can increase plain stock alone.
        int n=Math.min(end.family(id)-start.family(id),end.units(id)-start.units(id));
        if(n<=0)return null;
        boolean plain=t.inputs().keySet().stream().allMatch(key->
            start.count(key)-end.count(key)==start.units(key)-end.units(key));
        var result=new Baseline(t,new Stock(start.units(id),start.ordinary),Set.of())
            .compare(new Stock(end.units(id),end.ordinary),Set.of(),plain && taken==n && n==end.units(id)-start.units(id));
        return new Gain(recipe,n,result.batches());
    }

    record Worn(EquipmentSlot slot,Piece before,Set<String> feeds){
        Worn {feeds=Set.copyOf(feeds);}
        boolean same(Piece piece){
            return before.sameBase(piece) && Objects.equals(before.id(),piece.id());
        }
        // An item can move from a worn slot to the bag. Refuse twins in either snapshot.
        Piece unique(List<Piece> pieces){
            Piece found=null;
            for(var piece:pieces){
                if(!same(piece))continue;
                if(found!=null)return null;
                found=piece;
            }
            return found;
        }
        boolean accepts(Piece input,Piece output){
            return before.equals(input) && same(output) && output.left()>before.left();
        }
    }
    record Mended(Worn worn,Piece now,boolean took){
        int restored(){return now.left()-worn.before.left();}
        boolean low(){return (long)now.left()*5<=now.max();}
    }
    record RepairCheck(List<Mended> improved,int unclear){
        RepairCheck {improved=List.copyOf(improved);}
    }
    static RepairCheck compare(List<Worn> tracked,List<Piece> current,Map<EquipmentSlot,Piece> taken){
        var gains=new ArrayList<Mended>();
        int unclear=0;
        for(var row:tracked){
            var now=row.unique(current);
            if(now==null){unclear++;continue;}
            if(now.left()>row.before.left())gains.add(new Mended(row,now,now.equals(taken.get(row.slot))));
        }
        return new RepairCheck(gains,unclear);
    }
    record Balance(String item,int was,int carried,int stock,int free){
        int net(){return carried-was;}
        int held(){return stock-free;}
    }
    static List<Balance> balances(Pocket start,Pocket end,Ledger ledger,Set<String> feeds,Set<String> used){
        return feeds.stream().map(id->new Balance(id,start.units(id),end.units(id),ledger.stock(id),ledger.left(id)))
            .filter(b->b.net()!=0 || used.contains(b.item))
            .sorted(Comparator.<Balance>comparingInt(b->used.contains(b.item)?0:1)
                .thenComparingInt(b->b.net()<0?0:1).thenComparing(Balance::item)).toList();
    }

    static Map<Way,Set<String>> progress(Map<Way,Set<String>> pending){
        var copy=new EnumMap<Way,Set<String>>(Way.class);
        pending.forEach((way,missing)->copy.put(way,Set.copyOf(missing)));
        return Map.copyOf(copy);
    }
    static List<String> recorded(Map<Way,Set<String>> before,Map<Way,Set<String>> now){
        var done=new ArrayList<String>();
        for(var way:Way.values()){
            if(!before.containsKey(way)||!now.containsKey(way))continue;
            for(String key:new TreeSet<>(before.get(way)))if(!now.get(way).contains(key))done.add(key);
        }
        return List.copyOf(done);
    }
    static String criterion(String key){
        return switch(key){
            case "materials"->"中期备料";case "tube"->"电子管";case "component"->"铁或钢组件";
            case "cloth"->"坚韧布料";case "casing"->"黄铜机壳";case "ration"->"吃行粮";
            case "pearl"->"裂隙珍珠";case "table"->"切割台或回收台";
            default->throw new IllegalArgumentException("Unknown mid criterion");
        };
    }
    static Way route(String item){
        return switch(item){
            case TUBE_ID->Way.INDUSTRY;case CASING->Way.TRIP;case PEARL_ID->Way.ARCANA;
            default->null;
        };
    }
    // Pick a single continuation from the live route. Prefer the other requirement
    // to asking for a second copy of the item the player just collected.
    static String follow(String item,Map<Way,Set<String>> pending){
        var way=route(item);
        if(way==null || !pending.containsKey(way))return "";
        var missing=pending.get(way);
        if(missing.isEmpty())return way.title+"路线已记，查看工坊进度";
        String key=switch(way){case INDUSTRY->"tube";case ARCANA->"pearl";case TRIP->"casing";default->"";};
        if(missing.contains(key))return "先把"+criterion(key)+"放回主背包，复核登记";
        if(missing.contains("ration")&&!missing.contains("cloth"))return "下次饿了吃一份远征行粮";
        return "接着核对"+criterion(new TreeSet<>(missing).first());
    }
    static String product(String key){
        return switch(key){case "tube"->TUBE_ID;case "pearl"->PEARL_ID;case "casing"->CASING;default->"";};
    }
    // A placed or stored product may no longer appear in stock. Skip it only on
    // the short recommendation; keep all recipes in the explicit lane pages.
    static List<Choice> shortlist(List<Choice> choices,Map<Choice,Recipe> products,Set<String> seen,
                                  Set<String> takes,List<String> registered){
        var avoid=new HashSet<>(seen);
        avoid.addAll(takes);
        for(var key:registered)avoid.add(product(key));
        return choices.stream().filter(c->!products.containsKey(c)||
            !avoid.contains(products.get(c).target.item())).toList();
    }
    static Optional<Choice> forward(Ledger b,List<Choice> ranked,boolean improved,Set<String> spent){
        var safe=ranked.stream().filter(c->c.lane()!=Lane.TRADE)
            .filter(c->c.lane()!=Lane.CARE||!improved).toList();
        var first=recommend(b,safe);
        if(first.isPresent()||b.hasPair())return first;
        // The last ingot may have gone into the previous piece. Only price a gap
        // against an actual recipe with no outstanding reservations.
        return safe.stream().filter(c->c.cost().size()==1&&c.lane()!=Lane.CARE)
            .filter(c->c.cost().keySet().stream().allMatch(k->spent.contains(k)&&b.stock(k)==0)).findFirst();
    }
}
