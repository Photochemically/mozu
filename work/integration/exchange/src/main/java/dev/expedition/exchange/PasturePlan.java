package dev.expedition.exchange;

import java.util.*;
import java.util.function.ToIntFunction;

/** One query, one shared pantry. Counts are estimates, never claims against a player's inventory. */
final class PasturePlan {
    private PasturePlan() {}

    enum Herd {
        COW("牛","wheat"), SHEEP("羊","wheat"),
        CHICKEN("鸡","melon_seeds","pumpkin_seeds","beetroot_seeds","wheat_seeds"),
        RABBIT("兔","dandelion","carrot"), PIG("猪","beetroot","potato","carrot");
        final String label;
        final List<String> foods;
        Herd(String label,String... foods){
            this.label=label;
            this.foods=Arrays.stream(foods).map(s->"minecraft:"+s).toList();
        }
    }

    record Group(int adults,int ready,int fleece) {
        static final Group EMPTY=new Group(0,0,0);
        Group add(int age,boolean receptive,boolean shearable){
            if(age<0)return this;
            return new Group(adults+1,ready+(age==0 && receptive?1:0),fleece+(shearable?1:0));
        }
    }
    record Share(Herd herd,Group group,int pairs,Map<String,Integer> feed){}
    record Estimate(List<Share> groups,Map<String,Integer> taken){
        int remaining(String id,int owned){return Math.max(0,owned-taken.getOrDefault(id,0));}
        int pairs(){return groups.stream().mapToInt(Share::pairs).sum();}
    }

    static int keep(String id){
        return switch(id){
            case "minecraft:carrot","minecraft:melon_seeds","minecraft:pumpkin_seeds","minecraft:beetroot_seeds" -> 2;
            default -> Math.max(FarmOrders.reserve(id),KitchenPrep.keep(id));
        };
    }
    static Estimate allocate(Map<Herd,Group> groups,ToIntFunction<String> inventory){
        var available=new HashMap<String,Integer>();
        var used=new EnumMap<Herd,Map<String,Integer>>(Herd.class);
        var herds=Arrays.stream(Herd.values()).filter(h->groups.getOrDefault(h,Group.EMPTY).adults()>0).toList();
        for(var h:herds){
            used.put(h,new LinkedHashMap<>());
            for(var food:h.foods)available.computeIfAbsent(food,k->Math.max(0,inventory.applyAsInt(k)-keep(k)));
        }
        // Alternate whole pairs. A lone animal or a single spare food cannot tie up a kitchen bill.
        int[] pairs=new int[Herd.values().length];
        boolean allocated;
        do{
            allocated=false;
            for(var h:herds){
                if(pairs[h.ordinal()]>=groups.get(h).ready()/2)continue;
                if(h.foods.stream().mapToInt(available::get).sum()<2)continue;
                int needed=2;
                for(var food:h.foods){
                    int take=Math.min(needed,available.get(food));
                    if(take==0)continue;
                    available.merge(food,-take,Integer::sum);
                    used.get(h).merge(food,take,Integer::sum);
                    needed-=take;
                    if(needed==0)break;
                }
                pairs[h.ordinal()]++;
                allocated=true;
            }
        }while(allocated);
        var taken=new HashMap<String,Integer>();
        var rows=new ArrayList<Share>();
        for(var h:herds){
            used.get(h).forEach((id,n)->taken.merge(id,n,Integer::sum));
            rows.add(new Share(h,groups.get(h),pairs[h.ordinal()],Collections.unmodifiableMap(used.get(h))));
        }
        return new Estimate(List.copyOf(rows),Map.copyOf(taken));
    }
}
