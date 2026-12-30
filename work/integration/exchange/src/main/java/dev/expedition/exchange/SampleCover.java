package dev.expedition.exchange;

import java.util.*;
import java.util.function.ToIntFunction;
import static dev.expedition.exchange.Discovery.Site;

/** Copying is non-consuming. Each of the fourteen sites needs any one example.
 * All sherds and unique finds are protected independently of this calculation. */
final class SampleCover {
    private SampleCover(){}
    private record Option(String id,int sites,int cost){}
    private record Choice(List<String> ids,int cost){
        boolean better(Choice other){
            if(other==null || ids.size()!=other.ids.size())return other==null || ids.size()<other.ids.size();
            if(cost!=other.cost)return cost<other.cost;
            return Arrays.compare(ids.toArray(String[]::new),other.ids.toArray(String[]::new))<0;
        }
    }
    static Set<String> select(Map<String,List<Site>> samples,ToIntFunction<String> cost){
        var options=new ArrayList<Option>();
        int all=0,safe=0;
        for(String id:new TreeSet<>(samples.keySet())){
            int bits=0;
            for(var site:samples.get(id))bits|=1<<site.ordinal();
            int price=cost.applyAsInt(id);
            all|=bits;
            if(price==0)safe|=bits; // Already kept, e.g. in the off hand or treasured.
            else options.add(new Option(id,bits,price));
        }
        return Set.copyOf(best(all & ~safe,options,new HashMap<>()).ids);
    }
    private static Choice best(int needs,List<Option> options,Map<Integer,Choice> memo){
        if(needs==0)return new Choice(List.of(),0);
        if(memo.containsKey(needs))return memo.get(needs);
        Choice answer=null;
        int first=Integer.lowestOneBit(needs);
        for(var item:options)if((item.sites & first)!=0){
            var rest=best(needs & ~item.sites,options,memo);
            var ids=new ArrayList<>(rest.ids);
            ids.add(item.id);
            Collections.sort(ids);
            var next=new Choice(ids,rest.cost+item.cost);
            if(next.better(answer))answer=next;
        }
        memo.put(needs,answer);
        return answer;
    }
}
