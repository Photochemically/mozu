package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import static dev.expedition.exchange.Catalog.*;
import static dev.expedition.exchange.DepotRules.MC;
import static dev.expedition.exchange.MarketGoods.EM;

/** The two planting layouts are alternatives. Standing trees and unfinished processes are never stock. */
final class OrchardPlan {
    private OrchardPlan(){}
    static final String OAK=MC+"oak_sapling",DARK=MC+"dark_oak_sapling",SOIL=MC+"rooted_dirt",APPLE=MC+"apple",
        FERT="create:tree_fertilizer",DUST="immersiveengineering:dust_wood",MEAL=MC+"bone_meal",FLESH=MC+"rotten_flesh";
    static final List<String> TREES=List.of("oak","dark_oak","spruce","birch","jungle","acacia","cherry","mangrove");
    static final int FRUIT=4;
    static boolean read(JsonElement data){
        var rows=entries(data,"orchard");
        require(rows.size()==1,"Expected one orchard");
        var spec=rows.get(0).getAsJsonObject();
        fields(spec,"oak","dark","apples");
        require(integer(spec,"oak",4)==1 && integer(spec,"dark",4)==4 && integer(spec,"apples",4)==FRUIT,
            "Changed orchard targets");
        return true;
    }
    static Map<String,Integer> planting(boolean glass){
        var out=new LinkedHashMap<String,Integer>();
        out.put(OAK,1);
        out.put(DARK,glass?1:4);
        if(glass)out.put(SOIL,2);
        return out;
    }
    static MarketPlan.ListForTrip order(boolean glass,boolean service){
        var demand=planting(glass);
        demand.put(APPLE,FRUIT);
        if(service)demand.put(EM,1);
        var bill=new BrewPlan.Bill(0,0,0,0,0,List.of(),demand);
        return new MarketPlan.ListForTrip(bill,new MarketPlan.Routes(Set.of(),false,false,0,0),0,0);
    }
    static boolean seed(String id){return OAK.equals(id) || DARK.equals(id);}
    static boolean relevant(MarketGoods.Offer o){
        return o.earns() || APPLE.equals(o.result()) || seed(o.result());
    }
    static Map<String,Integer> mulch(int n){
        return Map.of(DUST,n*2,MEAL,n*2,FLESH,n);
    }
    static void nursery(StationPlan plan,boolean mix){
        var row=plan.row(StationPlan.Job.SHOP);
        row.title=DepotTask.Purpose.NURSERY.title;
        row.targets.putAll(planting(false));
        row.targets.put(FERT,2);
        row.targets.forEach((id,n)->row.gap(id,plan.draw(row,id,n)));
        row.notes.add("每种树补一棵，深色橡树需四株相邻。两份树木肥料是备用量，不保证长成或结果。");
        int need=row.missing.getOrDefault(FERT,0);
        if(need>0 && mix){
            plan.option(row,FERT,need,mulch(need));
            row.notes.add("或另供 "+need*250+" mB 水，在工作盆里搅拌林肥。已留的木屑不能再造纸。");
        }
    }

    // Uncharged output from one batch is never passed to another task or counted towards binding.
    record Log(String species,boolean stripped){
        String input(){return MC+(stripped?"stripped_":"")+species+"_log";}
        String board(){return MC+species+"_planks";}
        String slab(){return MC+species+"_slab";}
        String bare(){return MC+"stripped_"+species+"_log";}
        int chips(){return stripped?1:2;}
    }
    static final List<Log> LOGS=TREES.stream().flatMap(t->java.util.stream.Stream.of(new Log(t,true),new Log(t,false))).toList();
    record Cut(boolean hand,long sawFE,boolean press){
        static final Cut NONE=new Cut(false,0,false);
    }
    record Yield(int logs,int boards,int chips,long energy,int excluded){}
    static Yield yieldFor(Map<String,Integer> stock,Map<Log,Cut> routes,boolean saw){
        int n=0,boards=0,chips=0,unknown=0;
        long energy=0;
        for(var log:LOGS){
            int count=stock.getOrDefault(log.input(),0);
            if(count<=0)continue;
            var cut=routes.getOrDefault(log,Cut.NONE);
            if(saw?cut.sawFE<=0:!cut.hand){unknown+=count;continue;}
            n+=count;
            boards+=count*(saw?6:4);
            if(saw){chips+=count*log.chips();energy+=count*cut.sawFE;}
        }
        return new Yield(n,boards,chips,energy,unknown);
    }

    // Empty plank slots accept mixed species. A slab batch needs three matching boards.
    // Only route spare boards to other cells within this same task.
    private record Use(Log log,int slots,boolean saw,int slabs,int boardsOnHand,long energy){
        int size(){return saw?6:4;}
        int used(){return slots+(slabs>0?3-boardsOnHand:0);}
        boolean better(Use other){
            if(other==null)return true;
            if(used()!=other.used())return used()>other.used();
            if(slabs!=other.slabs)return slabs>other.slabs;
            return energy<other.energy;
        }
    }
    private static int slots(List<StationPlan.Requirement> pending,StationPlan.Craft craft,String item,String example){
        return (int)pending.stream().filter(c->c.example().equals(example) && craft.accepts(c.piece(),c.index(),item)).count();
    }
    private static void apply(List<StationPlan.Requirement> pending,StationPlan.Craft craft,String item,String example,int n){
        for(var it=pending.iterator();n>0 && it.hasNext();){
            var c=it.next();
            if(c.example().equals(example) && craft.accepts(c.piece(),c.index(),item)){it.remove();n--;}
        }
        if(n!=0)throw new IllegalStateException("Missing furniture cell");
    }
    private static final String PLANK=MC+"oak_planks",SLAB=MC+"oak_slab";
    private static int slabs(List<StationPlan.Requirement> pending,StationPlan.Craft craft,Log log){
        if(pending.stream().noneMatch(c->c.example().equals(SLAB)))return 0;
        int count=slots(pending,craft,log.slab(),SLAB);
        return count>0 && craft.slabs(log.species)?Math.min(6,count):0;
    }
    private static void makeSlabs(StationPlan plan,StationPlan.Row row,List<StationPlan.Requirement> pending,
                                  StationPlan.Craft craft,Log log,int n,int onHand){
        plan.hold(row,log.board(),onHand);
        apply(pending,craft,log.slab(),SLAB,n);
        row.make("三块同种木板切台阶",log.slab(),6,6-n);
    }
    static List<StationPlan.Requirement> boards(StationPlan plan,StationPlan.Row row,
                                               List<StationPlan.Requirement> deficits,StationPlan.Craft craft){
        var pending=new ArrayList<>(deficits);
        for(var tree:TREES){
            var log=new Log(tree,false);
            if(plan.left(log.board())<3)continue;
            int n=slabs(pending,craft,log);
            if(n>0)makeSlabs(plan,row,pending,craft,log,n,3);
        }
        int chips=0;
        long power=0;
        while(pending.stream().anyMatch(c->c.example().equals(PLANK) || c.example().equals(SLAB))){
            Use best=null;
            for(var log:LOGS){
                if(plan.left(log.input())==0)continue;
                var route=craft.cut(log);
                if(!route.hand && route.sawFE==0)continue;
                int boards=slots(pending,craft,log.board(),PLANK);
                int slab=slabs(pending,craft,log);
                int existing=slab>0?Math.min(3,plan.left(log.board())):0;
                int needed=slab>0?3-existing:0;
                if(boards+needed==0)continue;
                boolean saw=route.sawFE>0 && (!route.hand || boards+needed>4);
                var use=new Use(log,Math.min(boards,(saw?6:4)-needed),saw,slab,existing,saw?route.sawFE:0);
                if(use.better(best))best=use;
            }
            if(best==null)break;
            var log=best.log;
            plan.hold(row,log.input(),1);
            apply(pending,craft,log.board(),PLANK,best.slots);
            row.make(best.saw?"锯木机带锯片":"原木手作",log.board(),best.size(),best.size()-best.used());
            if(best.slabs>0)makeSlabs(plan,row,pending,craft,log,best.slabs,best.boardsOnHand);
            if(best.saw){power+=best.energy;chips+=log.chips();}
        }
        if(power>0)row.notes.add("按全程供电和装锯片估算，需 "+power+" FE，另收木屑 "+chips+" 份。先收料再排造纸或林肥。");
        return pending;
    }
}
