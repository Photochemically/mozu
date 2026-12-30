package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.Catalog.*;
import static dev.expedition.exchange.FieldKits.Mode;

/** A projection of one closed trip onto today's bag. No stack identities in the receipt. */
record HaulPlan(Map<String,Integer> gains, Map<Bundle,Integer> stock, Map<Bundle,Integer> surplus,
                Map<Bundle,Integer> returned, List<Hold> holds, Map<String,Integer> carried) {
    enum Reason { SAMPLE, LIGHT, MEAL, POWDER }
    record Hold(String id,int count,Reason reason) {}
    static Bundle unit(String id){return new Bundle(id,1);}
    HaulPlan {
        gains=Map.copyOf(gains);
        stock=Map.copyOf(stock);
        surplus=Map.copyOf(surplus);
        returned=Map.copyOf(returned);
        holds=List.copyOf(holds);
        carried=Map.copyOf(carried);
    }
    static boolean treasure(String id){
        return Discovery.sherd(id) || id.endsWith("_smithing_template") || id.startsWith("minecraft:music_disc_")
            || switch(id){
                case "minecraft:disc_fragment_5","minecraft:heart_of_the_sea","minecraft:sniffer_egg",
                     "minecraft:echo_shard","minecraft:filled_map","minecraft:enchanted_book",
                     "minecraft:dragon_egg","minecraft:nether_star","minecraft:enchanted_golden_apple",
                     "minecraft:totem_of_undying","minecraft:elytra" -> true;
                default -> false;
            };
    }
    int raw(String id){return returned.getOrDefault(unit(id),0);}
    int count(Map<Bundle,Integer> counts,String id){
        return counts.entrySet().stream().filter(e->e.getKey().item().equals(id)).mapToInt(Map.Entry::getValue).sum();
    }
    int total(String id){return count(returned,id);}
    int unsorted(String id){return Math.max(0,carried.getOrDefault(id,0)-count(stock,id));}
    int held(String id,Reason reason){
        return holds.stream().filter(h->h.reason==reason && h.id.equals(id)).mapToInt(Hold::count).sum();
    }

    private List<Bundle> bill(FieldRation r,FieldRation.Route route){
        return List.of(new Bundle(r.food,route.yield),unit(route==FieldRation.Route.HAND?r.hand:r.basin),unit(FieldRation.WRAP));
    }
    private int ingredient(Bundle cost,String focus){
        return cost.item().equals(focus)?raw(focus):surplus.getOrDefault(cost.withCount(1),0);
    }
    int servings(FieldRation r,FieldRation.Route route,String focus){
        if(!r.ingredients(route).contains(focus))return 0;
        return route.yield*bill(r,route).stream().mapToInt(c->ingredient(c,focus)/c.count()).min().orElse(0);
    }
    List<Bundle> missing(FieldRation r,FieldRation.Route route,String focus){
        return bill(r,route).stream().filter(c->ingredient(c,focus)<c.count())
            .map(c->c.withCount(c.count()-ingredient(c,focus))).toList();
    }
    static final class Planner {
        private final JourneyBook trip;
        private final Map<Bundle,Integer> stock,free;
        private final Map<String,Integer> gains=new TreeMap<>(),carried;
        private final List<Hold> holds=new ArrayList<>();
        Planner(JourneyBook trip,Map<Bundle,Integer> inventory,Map<String,Integer> carried){
            require(trip.end()!=null,"Return first");
            this.trip=trip;
            this.carried=Map.copyOf(carried);
            for(var c:trip.changes())if(c.delta()>0)gains.put(c.id(),c.delta());
            stock=Map.copyOf(inventory);
            free=new HashMap<>(stock);
            var totals=new HashMap<String,Integer>();
            for(var e:stock.entrySet()){
                var key=e.getKey();
                require(key.count()==1 && e.getValue()>0 && e.getValue()<=JourneyBook.LIMIT,"Invalid stock");
                int total=totals.merge(key.item(),e.getValue(),Integer::sum);
                require(total<=carried.getOrDefault(key.item(),0),"Missing physical stock");
                if(treasure(key.item()))free.remove(key);
            }
        }
        int free(String id){return free.getOrDefault(unit(id),0);}
        void hold(String id,int count,Reason reason){
            if(count==0)return;
            require(count>0 && count<=free(id),"Conflicting reservations");
            free.put(unit(id),free(id)-count);
            holds.add(new Hold(id,count,reason));
        }
        void sample(String id){
            if(free(id)>0 && holds.stream().noneMatch(h->h.id.equals(id) && h.reason==Reason.SAMPLE))
                hold(id,1,Reason.SAMPLE);
        }
        Map<String,Integer> ordinary(){
            var bag=new HashMap<String,Integer>();
            free.forEach((key,n)->{if(key.grade()==Weaves.Quality.NONE && n>0)bag.put(key.item(),n);});
            return bag;
        }
        private int keepLights(Set<String> kinds,int remaining){
            for(var name:new TreeSet<>(kinds)){
                if(remaining==0)break;
                String id=DepartureLights.MC+name;
                int n=Math.min(remaining,free(id));
                hold(id,n,Reason.LIGHT);
                remaining-=n;
            }
            return remaining;
        }
        // On dry land spend torches first. For a dive a torch is an ingredient, never a ready lamp.
        void packed(JourneyBook.Stock target,boolean meals,boolean powders){
            int lights=target.lights();
            if(trip.mode()!=Mode.DIVE)lights=keepLights(DepartureLights.DRY,lights);
            keepLights(DepartureLights.WET,lights);
            if(meals){
                String id=FieldRation.valueOf(trip.mode().name()).item;
                hold(id,Math.min(target.meals(),free(id)),Reason.MEAL);
            }
            if(powders){
                String id=FieldFind.valueOf(trip.mode().name()).item;
                hold(id,Math.min(target.powders(),free(id)),Reason.POWDER);
            }
        }
        Departure.LightPlan lamps(int packed,int target,Set<Departure.Lamp> routes){
            var light=DepartureLights.count(Map.of(),ordinary());
            boolean dive=trip.mode()==Mode.DIVE;
            var bill=light.plan(dive,Math.max(0,target-packed),routes);
            // Torches crafted in this bill never count as existing input a second time.
            int charcoal=Math.min(free("minecraft:charcoal"),bill.batches());
            hold("minecraft:charcoal",charcoal,Reason.LIGHT);
            hold("minecraft:coal",bill.batches()-charcoal,Reason.LIGHT);
            hold("minecraft:stick",bill.batches(),Reason.LIGHT);
            hold("minecraft:torch",Math.min(light.torches(),bill.lanterns()),Reason.LIGHT);
            hold("minecraft:iron_nugget",8*bill.lanterns(),Reason.LIGHT);
            hold("minecraft:glowstone_dust",4*bill.glow(),Reason.LIGHT);
            hold("minecraft:prismarine_crystals",5*bill.sea(),Reason.LIGHT);
            hold("minecraft:prismarine_shard",bill.reserved(),Reason.LIGHT);
            return bill;
        }
        FieldRation.Batch meals(FieldRation r,int need,boolean hand,boolean mix){
            require(r.mode==trip.mode() && need>=0,"Wrong meal route");
            var bag=new FieldRation.Stock(0,free(r.food),free(r.hand),free(r.basin),hand,mix);
            var meal=Departure.cook(bag,free(FieldRation.WRAP),need);
            hold(r.hand,meal.hand(),Reason.MEAL);
            hold(r.basin,meal.mix(),Reason.MEAL);
            hold(r.food,meal.total(),Reason.MEAL);
            hold(FieldRation.WRAP,meal.mix()+meal.hand(),Reason.MEAL);
            return meal;
        }
        int powders(int need,List<FieldFind.Supply> supplies){
            int made=0;
            var seen=new HashSet<String>();
            for(var input:supplies){
                if(made>=need)break;
                var source=input.source();
                require(FieldFind.valueOf(trip.mode().name()).sources.contains(source),"Wrong powder route");
                if(!seen.add(source.id()) || input.possible()==0)continue;
                int n=Math.min(Math.min(input.available(),free(source.id())),(need-made+source.count()-1)/source.count());
                hold(source.id(),n,Reason.POWDER);
                made+=n*source.count();
            }
            return made;
        }
        HaulPlan finish(){
            var returned=new HashMap<Bundle,Integer>();
            for(var e:free.entrySet()){
                String id=e.getKey().item();
                int gain=gains.getOrDefault(id,0);
                if(gain==0)continue;
                // Original cargo and refills are ungraded. Deduct the whole baseline from each
                // grade before limiting by current free stock. This can understate, never stack
                // alternatives or turn a tagged souvenir into ordinary returned material.
                // Goods added after closing cannot inflate two quality buckets.
                int baseline=Math.max(trip.end().items().get(id),carried.getOrDefault(id,0))-gain;
                int n=Math.min(e.getValue(),Math.min(gain,stock.get(e.getKey())-baseline));
                if(n>0)returned.put(e.getKey(),n);
            }
            return new HaulPlan(gains,stock,free,returned,holds,carried);
        }
    }
}
