package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.Catalog.*;

/** An offer consumes one or two exact goods. Standard and open-window quotes never share a plan. */
final class HaulMarket {
    private HaulMarket(){}
    record Bid(String job,int level,Bundle first,Bundle second,int pay,int stock,int base){
        Bid {
            require(first.count()>=1 && first.count()<=64 && base>0 && base<=64 && pay>=1 && pay<=64
                && stock>=0 && stock<=64,"Invalid buyback");
            if(second!=null)require(!first.item().equals(second.item()) && second.count()>0 && second.count()<=64,
                "Ambiguous payment");
        }
        List<Bundle> costs(){return second==null?List.of(first):List.of(first,second);}
        int batches(Map<Bundle,Integer> pool){
            int n=stock;
            for(var item:costs())n=Math.min(n,pool.getOrDefault(item.withCount(1),0)/item.count());
            return n;
        }
        int missing(Map<Bundle,Integer> pool,Bundle part){
            return Math.max(0,part.count()-pool.getOrDefault(part.withCount(1),0));
        }
        boolean relevant(HaulPlan plan){
            return costs().stream().anyMatch(b->plan.returned().containsKey(b.withCount(1)));
        }
        // An alternative quote can borrow the other ingredient from stock. At least one
        // entire side of every batch must come from this trip, even for the common barter.
        int withStores(HaulPlan plan){
            int matching=0;
            for(var cost:costs())matching=Math.max(matching,plan.returned().getOrDefault(cost.withCount(1),0)/cost.count());
            return Math.min(matching,batches(plan.surplus()));
        }
        void take(Map<Bundle,Integer> pool,int batches){
            require(batches>=0 && batches<=batches(pool),"Overcommitted goods");
            for(var c:costs())pool.merge(c.withCount(1),-batches*c.count(),Integer::sum);
        }
    }
    record Pick(Bid bid,int batches){
        int paid(){return batches*bid.pay;}
    }
    record Basket(List<Pick> picks){
        Basket { picks=List.copyOf(picks); }
        int total(){return picks.stream().mapToInt(Pick::paid).sum();}
    }
    // A mixed order is a standalone fallback at a real shop, never an addition to the basket.
    static Optional<Pick> alternative(List<Bid> bids,HaulPlan haul){
        return bids.stream().map(b->new Pick(b,b.withStores(haul)))
            .filter(p->p.batches()>p.bid().batches(haul.returned()))
            .max(Comparator.comparingInt(Pick::paid));
    }
    // Normal bills may compete for paper, redstone, coal, etc. Most goods appear once.
    // Only memoize the shared inputs that can still affect a later decision.
    private record State(int next,List<Integer> stock){}
    private record Step(int total,int batches){}
    private static final int LIMIT=4096;
    private static final class Search {
        final List<Bid> orders;
        final List<List<Bundle>> shared=new ArrayList<>();
        final Map<State,Step> memo=new HashMap<>();
        int visits;
        Search(List<Bid> orders){
            this.orders=orders;
            var first=new LinkedHashMap<Bundle,Integer>();
            var last=new HashMap<Bundle,Integer>();
            for(int i=0;i<orders.size();i++)for(var item:orders.get(i).costs()){
                var k=item.withCount(1);
                first.putIfAbsent(k,i);
                last.put(k,i);
            }
            for(int i=0;i<orders.size();i++){
                int index=i;
                shared.add(first.keySet().stream().filter(k->first.get(k)<index && last.get(k)>=index).toList());
            }
        }
        Step best(int pos,Map<Bundle,Integer> available){
            if(pos>=orders.size())return new Step(0,0);
            var state=new State(pos,shared.get(pos).stream().map(k->available.getOrDefault(k,0)).toList());
            if(memo.containsKey(state))return memo.get(state);
            var row=orders.get(pos);
            int max=row.batches(available);
            if(visits>=LIMIT)return new Step(0,max);
            Step answer=new Step(-1,0);
            for(int n=max;n>=0;n--){
                visits++;
                var rest=new HashMap<>(available);
                row.take(rest,n);
                int amount=n*row.pay+best(pos+1,rest).total;
                if(amount>answer.total)answer=new Step(amount,n);
                if(visits>=LIMIT)break;
            }
            if(visits<LIMIT)memo.put(state,answer);
            return answer;
        }
    }
    static Basket plan(List<Bid> options,Map<Bundle,Integer> pool){
        var rows=options.stream().filter(b->b.batches(pool)>0)
            .sorted(Comparator.comparingInt(Bid::pay).reversed().thenComparing(Bid::job)
                .thenComparing(b->b.first.item()).thenComparingInt(Bid::level)).toList();
        var left=new HashMap<>(pool);
        var picks=new ArrayList<Pick>();
        // Unusually large third-party menus use a deterministic feasible plan with no recursion.
        var search=rows.size()<=48?new Search(rows):null;
        for(int i=0;i<rows.size();i++){
            var row=rows.get(i);
            int n=search==null?row.batches(left):search.best(i,left).batches;
            if(n>0){
                row.take(left,n);
                picks.add(new Pick(row,n));
            }
        }
        return new Basket(picks);
    }
}
