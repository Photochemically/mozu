package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.CoastPlan.LIVE;
import static dev.expedition.exchange.MarketGoods.*;
import static dev.expedition.exchange.MarketPlan.*;

/** Optional one-per-species transport checklist, not a collection unlock or a census of world entities. */
record CoastPond(Map<String,Integer> live,int water,int empty,int emeralds){
    CoastPond{
        live=Map.copyOf(live);
        if(!LIVE.containsAll(live.keySet()) || water<0 || empty<0 || emeralds<0)throw new IllegalArgumentException();
    }
    Map<String,Integer> absent(){
        var need=new TreeMap<String,Integer>();
        for(var bucket:LIVE)if(live.getOrDefault(bucket,0)==0)need.put(bucket,1);
        return need;
    }
    int toFill(){return Math.min(empty,Math.max(0,absent().size()-water));}
    int toMake(){return Math.max(0,absent().size()-water-empty);}

    static boolean relevant(Shop shop,Offer o){
        if(!o.known(shop) || !LIVE.contains(o.result()) || o.count()!=1 || !o.second().isEmpty())return false;
        return shop==Shop.PIER || shop==Shop.ROAD && o.base()==5 && o.max()==4;
    }
    // A quoted alternative. A purchased bucket replaces a catch, it does not refund an empty bucket.
    Quote quote(Shop shop,List<Offer> offers){
        if(offers.size()>100)throw new IllegalArgumentException();
        var need=absent();
        var wallet=new HashMap<>(Map.of(EM,emeralds));
        var start=new Basket(wallet,need,Map.of());
        var lines=new ArrayList<Line>();
        var seen=new HashSet<Integer>();
        for(var o:offers){
            if(!relevant(shop,o) || !seen.add(o.slot()))continue;
            int wanted=o.possible(wallet)>0 && need.remove(o.result())!=null?1:0;
            o.charge(wallet,wanted);
            lines.add(new Line(o,o.possible(start.free()),wanted));
        }
        var end=new Basket(wallet,need,Map.of());
        return new Quote(start,end,List.copyOf(lines),emeralds-wallet.get(EM),0,Map.of());
    }
}
