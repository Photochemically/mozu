package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.WorkFloor.*;

/** One suggestion per visit. Alternatives compete for the same ordinary supplies. */
final class SpendPlan {
    private SpendPlan(){}
    enum Lane {
        GEAR("装备"),WORK("工坊"),CARE("维修"),STUDY("研习"),TRADE("交易");
        final String label;
        Lane(String label){this.label=label;}
        String key(){return name().toLowerCase(Locale.ROOT);}
    }
    enum Base { PENDING, DONE, UNAVAILABLE }
    enum Hold {
        PACK("留样或补给"),GOAL("已记目标共用"),STUDY("中期登记"),CARE("紧急维修");
        final String name;
        Hold(String name){this.name=name;}
    }
    record Lock(String item,Hold reason,int units){}
    record Ledger(Map<String,Integer> plain,Map<String,Integer> free,List<Lock> locks,Base base,int largest){
        Ledger {
            plain=Map.copyOf(plain);
            free=Map.copyOf(free);
            locks=List.copyOf(locks);
        }
        int left(String id){return free.getOrDefault(id,0);}
        int stock(String id){return plain.getOrDefault(id,0);}
        int held(String id,Hold reason){
            return locks.stream().filter(h->h.item.equals(id)&&h.reason==reason).mapToInt(Lock::units).sum();
        }
        boolean hasPair(){return base==Base.PENDING && stock(DARK)>0 && stock(FABRIC_ID)>=4;}
        boolean split(){return stock(FABRIC_ID)>=4 && largest<4;}
        Ledger care(RepairRoster.Plan plan){
            var money=new TreeMap<>(free);
            var pins=new ArrayList<>(locks);
            for(var row:plan.rows())if(row.job().critical())for(var draw:row.draws()){
                var key=draw.step().material();
                if(!key.equals(RepairRoster.Supply.plain(key.id())))throw new IllegalArgumentException("Plain repair only");
                hold(money,pins,key.id(),Hold.CARE,draw.allocated());
            }
            return new Ledger(plain,money,pins,base,largest);
        }
    }
    private static void hold(Map<String,Integer> stock,List<Lock> out,String id,Hold kind,int n){
        if(n==0)return;
        if(n<0||stock.getOrDefault(id,0)<n)throw new IllegalArgumentException("Conflicting hold");
        stock.put(id,stock.get(id)-n);
        out.add(new Lock(id,kind,n));
    }
    static Ledger prepare(ReturnPlan.Stock s,Base base){
        if(s.receipt()||s.uncertain())throw new IllegalArgumentException("Use a verified backpack");
        var plain=new TreeMap<String,Integer>();
        s.haul().stock().forEach((key,n)->{
            if(key.equals(HaulPlan.unit(key.item()))&&!HaulPlan.treasure(key.item()))plain.put(key.item(),n);
        });
        var free=new TreeMap<>(plain);
        var locks=new ArrayList<Lock>();
        plain.forEach((id,n)->{
            int leftover=s.haul().surplus().getOrDefault(HaulPlan.unit(id),0);
            hold(free,locks,id,Hold.PACK,n-leftover);
            if(s.reserved(id))hold(free,locks,id,Hold.GOAL,leftover);
        });
        if(base==Base.PENDING){
            // Registration needs possession, so overlapping holds are not additive.
            var mid=MidReserve.before(plain.getOrDefault(FABRIC_ID,0),plain.getOrDefault(THREAD,0));
            Map.of(DARK,1,FABRIC_ID,mid.fabric(),THREAD,mid.threads()).forEach((id,target)->{
                int remaining=free.getOrDefault(id,0);
                int other=plain.getOrDefault(id,0)-remaining;
                hold(free,locks,id,Hold.STUDY,Math.min(remaining,Math.max(0,target-other)));
            });
        }
        locks.sort(Comparator.comparing(Lock::item).thenComparing(Lock::reason));
        return new Ledger(plain,free,locks,base,s.stableStack());
    }

    // A verified recipe or a catalogue order, never an instruction to execute it.
    record Choice(Lane lane,String title,String note,Map<String,Integer> cost,Site site,int priority,String link){
        Choice {
            if(cost.isEmpty()||cost.values().stream().anyMatch(n->n<=0))throw new IllegalArgumentException("Empty price");
            cost=Collections.unmodifiableMap(new TreeMap<>(cost));
        }
        int shortage(Ledger b){
            int total=0;
            for(var e:cost.entrySet())total+=Math.max(0,e.getValue()-b.left(e.getKey()));
            return total;
        }
        int batches(Ledger b){
            return cost.entrySet().stream().mapToInt(e->b.left(e.getKey())/e.getValue()).min().orElse(0);
        }
        boolean supplied(Ledger b){return shortage(b)==0;}
        boolean actionable(Ledger b){return lane!=Lane.TRADE && site.level()==Level.READY && supplied(b);}
        int roomAfter(Ledger b,String id){return b.left(id)-cost.getOrDefault(id,0);}
        boolean displaces(Ledger b,Choice other){
            if(this==other||!supplied(b)||!other.supplied(b))return false;
            return other.cost.entrySet().stream().anyMatch(e->roomAfter(b,e.getKey())<e.getValue());
        }
    }
    static List<Choice> rank(Ledger b,List<Choice> offers){
        // A missing workstation or an unvisited merchant isn't a ready operation.
        return offers.stream().sorted(Comparator.<Choice>comparingInt(c->
                c.actionable(b)?0:c.lane==Lane.TRADE?3:c.supplied(b)?1:2)
            .thenComparingInt(c->c.shortage(b)).thenComparingInt(Choice::priority)
            .thenComparing(c->c.site.level()).thenComparing(Choice::title)).toList();
    }
    static Optional<Choice> recommend(Ledger b,List<Choice> ranked){
        if(b.hasPair())return Optional.empty();
        // One funded option beats collecting for an unrelated branch. A catalogue is not a promise.
        var funded=ranked.stream().filter(c->c.supplied(b)).findFirst();
        if(funded.isPresent())return funded;
        return ranked.stream().filter(c->c.lane!=Lane.TRADE)
            .filter(c->c.cost.keySet().stream().anyMatch(id->b.left(id)>0))
            .filter(c->c.cost.entrySet().stream().noneMatch(e->
                b.left(e.getKey())<e.getValue() && b.stock(e.getKey())>b.left(e.getKey())))
            .findFirst();
    }
    static List<Choice> conflicts(Ledger b,List<Choice> choices,Choice selected){
        return choices.stream().filter(c->selected.displaces(b,c))
            .sorted(Comparator.comparingInt(c->c.lane==selected.lane?1:0)).toList();
    }
}
