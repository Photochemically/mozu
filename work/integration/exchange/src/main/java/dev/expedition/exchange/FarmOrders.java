package dev.expedition.exchange;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.*;
import java.util.function.ToIntFunction;
import static dev.expedition.exchange.Catalog.*;

/** Extra business for existing tagged residents. Vanilla still owns stock, prices and restocks. */
final class FarmOrders {
    private FarmOrders() {}
    private static Bundle food(String item,int n){return new Bundle("minecraft:"+item,n);}
    private static Demand basket(String job,String side,String goods,int n){
        return new Demand(job,2,food(side,2),food(goods,n),1,2,4);
    }
    private static Order process(String job,String crop,int n,String output){
        return new Order(job,2,1,food(crop,n),new Bundle(output,2),2,4);
    }
    // A discount may reduce the side dish to one. Slot B alone must still pay the full staple.
    static final List<Demand> BASKETS=List.of(
        basket("engineer","bread","baked_potato",16),
        basket("machinist","pumpkin_pie","dried_kelp",24),
        basket("outfitter","honeycomb","cookie",32));
    static final List<Order> SERVICES=List.of(
        process("engineer","wheat_seeds",12,"immersiveengineering:fertilizer"),
        process("machinist","apple",4,"create:honeyed_apple"),
        process("outfitter","sweet_berries",8,"create:chocolate_glazed_berries"));

    private static JsonObject section(JsonObject root,String name){
        var part=new JsonObject();
        part.add("schema",root.get("schema"));
        part.add(name,root.get(name));
        return part;
    }

    static Catalog extend(Catalog current,JsonElement data){
        var root=data.getAsJsonObject();
        fields(root,"schema","orders","demand");
        var offers=Catalog.read(section(root,"orders"),null).withDemand(section(root,"demand"));
        require(offers.orders().equals(SERVICES) && offers.demand().equals(BASKETS),"Unexpected farm terms");
        for(var o:SERVICES){
            require(current.orders().stream().anyMatch(x->x.job().equals(o.job())),"Missing resident");
            for(var old:current.orders())
                require(!old.result().item().equals(o.result().item()) &&
                    !old.input().item().equals(o.result().item()) &&
                    !(old.job().equals(o.job()) && old.input().item().equals(o.input().item())),"Conflicting farm service");
            for(var d:current.demand())
                require(!d.goods().item().equals(o.result().item()) &&
                    !d.support().item().equals(o.result().item()),"Farm buyback");
        }
        for(var b:BASKETS){
            var inputs=Set.of(b.support().item(),b.goods().item());
            for(var old:current.orders())require(!inputs.contains(old.result().item()),"Basket resale");
            for(var d:current.demand())
                require(!d.present(b.support().item(),b.goods().item(),CURRENCY),"Duplicate basket");
        }
        var orders=new ArrayList<>(current.orders());
        orders.addAll(SERVICES);
        var requests=new ArrayList<>(current.demand());
        requests.addAll(BASKETS);
        return new Catalog(List.copyOf(orders),current.nodes(),List.copyOf(requests));
    }

    static boolean enabled(Catalog catalog){
        return catalog.orders().containsAll(SERVICES) && catalog.demand().containsAll(BASKETS);
    }
    static boolean farm(TradeDesk.Row row){
        return SERVICES.stream().anyMatch(x->x.job().equals(row.job()) && x.result().equals(row.result()))
            || BASKETS.stream().anyMatch(x->x.job().equals(row.job()) && x.goods().equals(row.second()) && x.support().equals(row.first()));
    }

    // Leave seed and a small meal at home. No inventory mutation, future sale proceeds or stock promises.
    static int reserve(String item){
        return switch(item){
            case "minecraft:wheat_seeds" -> 8;
            case "minecraft:bread" -> 2;
            case "minecraft:baked_potato","minecraft:sweet_berries" -> 4;
            default -> 0;
        };
    }
    static List<TradeDesk.Plan> plan(List<TradeDesk.Row> rows,ToIntFunction<Bundle> inventory){
        Map<String,Integer> remaining=new HashMap<>();
        for(var r:rows)for(var input:List.of(r.first(),r.second()))
            remaining.computeIfAbsent(input.item(),id->inventory.applyAsInt(input)-reserve(id));
        int[] batches=new int[rows.size()];
        // Fund one of each available service before repeating any one of them.
        int rounds=rows.stream().mapToInt(TradeDesk.Row::limit).max().orElse(0);
        for(int round=0;round<rounds;round++){
            for(int i=0;i<rows.size();i++){
                var r=rows.get(i);
                if(batches[i]>=r.limit() || remaining.get(r.first().item())<r.first().count()
                    || remaining.get(r.second().item())<r.second().count())continue;
                for(var input:List.of(r.first(),r.second()))remaining.merge(input.item(),-input.count(),Integer::sum);
                batches[i]++;
            }
        }
        var plans=new ArrayList<TradeDesk.Plan>();
        for(int i=0;i<rows.size();i++){
            var r=rows.get(i);
            plans.add(batches[i]>0?new TradeDesk.Plan(r,0,0,batches[i]):
                new TradeDesk.Plan(r,Math.max(0,r.first().count()-remaining.get(r.first().item())),
                    Math.max(0,r.second().count()-remaining.get(r.second().item())),0));
        }
        return List.copyOf(plans);
    }
}
